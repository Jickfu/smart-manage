package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.common.PublishedPages;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/** 单据设计器与应用方案共用的发布校验及写入逻辑，事务由各自的业务入口持有。 */
@Component
@RequiredArgsConstructor
class BillDesignWriter {
    private final BillDesignMapper mapper;
    private final BillEvolutionPlanner evolutions;
    private final BillEvolutionStore store;
    private final BillCatalogWriter catalog;
    private final BillPlugins plugins;
    private final FormulaCatalog functions;
    private final CodeBillCatalog codeBills;
    private final BillReferences references;
    private final BillObjectDefinitions definitions;
    private final BillApprovalStore approvals;
    private final BillAttachmentStore attachments;
    private final CurrentUserContext user;
    private final BillDefinitionCodec codec;
    private final BillNumbers numbers;
    private final BillResourceProvider resources;
    private final WorkspaceGrouping grouping;
    private final BillTemplateStore templates;
    private final JdbcTemplate jdbc;
    private final List<BillPublicationGuard> guards;

    private void reserve(String key) {
        BillChecks.requireContext(key);
        PublishedPages.reserve(jdbc, key);
    }

    BillDesignEntity lock(String key) {
        reserve(key);
        return mapper.lockDesign(key);
    }

    void lockDelivery(String key) {
        reserve(key);
        // 业务命令可能按引用或下推顺序先后持有多张单据的共享锁。批量交付不能持有部分排他锁再等它们释放。
        try {
            mapper.lockDelivery(key);
        } catch (CannotAcquireLockException conflict) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "单据正在使用，请稍后重试：" + key, conflict);
        }
    }

    BillDesignEntity save(BillDefinitionForm model, BillDesignEntity entity, Long workspaceGroupId) {
        check(workspaceGroupId == null || entity == null, "已保存单据请从应用开发调整分组");
        codeBills.requireAvailable(model.objectKey());
        resources.validate(model);
        long appId = catalog.application(model.objectKey());
        if (entity == null) {
            catalog.checkNew(model.objectKey(), appId);
            entity = new BillDesignEntity();
            entity.setObjectKey(model.objectKey());
            entity.setPublishedVersion(0);
            entity.setVersion(0);
            entity.setCreateUser(user.getUserId());
        } else if (entity.getPublishedVersion() > 0) {
            MasterDataChecks.compatible(codec.read(entity.getDraft()), model);
        }
        setDraft(entity, model);
        if (entity.getId() == null) {
            current(mapper.insert(entity) == 1);
            if (workspaceGroupId != null) {
                String key = entity.getObjectKey();
                grouping.assign(key.substring(0, key.lastIndexOf('.')), "BILL", entity.getId().toString(), workspaceGroupId);
            }
        } else {
            current(mapper.updateById(entity) == 1);
        }
        return entity;
    }

    private void setDraft(BillDesignEntity entity, BillDefinitionForm model) {
        String draft = codec.write(model);
        check(draft.length() <= 1_000_000, "单据设计内容过大");
        entity.setName(model.name());
        entity.setDraft(draft);
        entity.setUpdateUser(user.getUserId());
    }

    record Publication(BillDesignEntity entity, Long appId, BillDefinitionForm installed, BillDefinitionForm next,
            Map<String, String> referenceSources, List<String> publicationIssues, boolean pendingNumberBinding) {
        int previousVersion() {
            return entity == null ? 0 : entity.getPublishedVersion();
        }

        int nextVersion() {
            return previousVersion() + (Objects.equals(installed, next) ? 0 : 1);
        }
    }

    Publication prepare(BillDesignEntity entity, BillDefinitionForm model, Map<String, BillDescriptor> candidates, boolean lock) {
        return prepare(entity, model, candidates, lock, null);
    }

    Publication prepare(BillDesignEntity entity, BillDefinitionForm model, Map<String, BillDescriptor> candidates, boolean lock, String creatingApplication) {
        BillChecks.publish(model);
        codeBills.requireAvailable(model.objectKey());
        resources.validate(model);
        plugins.validate(model);
        new BillRulePlan(model, functions);
        references.checkCategories(model, lock);
        var sources = definitions.checkReferences(model, candidates, lock);
        check(creatingApplication == null || !lock && entity == null, "仅新建应用的只读预检可使用候选目录");
        Long appId = null;
        if (creatingApplication == null) {
            appId = catalog.application(model.objectKey(), lock);
        } else {
            catalog.checkPendingApplication(model.objectKey(), creatingApplication);
        }
        BillDefinitionForm installed = null;
        var publicationIssues = new ArrayList<String>();
        if (entity == null || entity.getPublishedVersion() == 0) {
            catalog.checkNew(model.objectKey(), appId);
            catalog.checkOwnership(null, model, null, lock);
        } else {
            String previous = mapper.release(entity.getId(), entity.getPublishedVersion());
            check(previous != null, "已发布定义不存在，请核对发布记录");
            installed = codec.read(previous);
            catalog.checkOwnership(installed, model, entity.getFeatureId(), lock);
            if (!installed.equals(model)) {
                definitions.checkDisclosure(installed, model);
                // 方案预检收集全部占用，正式发布持锁后重新核对。非审批单也可能存有正式附件。
                publicationIssues.addAll(approvals.publicationIssues(installed, model));
                if (installed.attachments() != null && model.attachments() == null && attachments.inUse(model.objectKey())) {
                    publicationIssues.add("已有正式附件或历史审批材料，不能移除附件面板");
                }
                if (lock) {
                    check(publicationIssues.isEmpty(), String.join("；", publicationIssues));
                }
            }
            var next = BillDescriptors.published(model, entity.getPublishedVersion() + 1);
            guards.forEach(guard -> guard.validate(next));
            // 首次发布的 checkNew 已核对整个权限前缀，只有升级需要区分原有和新增操作。
            catalog.checkCommands(installed, model);
        }
        boolean pendingNumberBinding = !numbers.preflight(installed, model);
        return new Publication(entity, appId, installed, model, sources, List.copyOf(publicationIssues), pendingNumberBinding);
    }

    List<String> steps(Publication plan) {
        return evolution(plan, null, List.of(), false).summary().changes();
    }

    BillEvolutionPlanner.Plan evolution(Publication plan, List<Fill> fills, List<String> impacts, boolean executing) {
        if (fills == null) {
            fills = plan.entity() == null ? List.of() : store.draft(plan.entity().getId());
        }
        return evolutions.prepare(plan, fills, changes(plan), impacts, executing);
    }

    private List<String> changes(Publication plan) {
        var steps = new ArrayList<String>();
        if (plan.installed() == null) {
            steps.add("登记功能、菜单与操作权限，不自动给角色授权");
        }
        var next = plan.next();
        if (!Objects.equals(plan.installed() == null ? null : plan.installed().commands(), next.commands())) {
            steps.add("更新操作按钮，新登记的自定义操作须独立授权，已移除的编码不可复用");
        }
        if (!Objects.equals(plan.installed() == null ? null : plan.installed().attachments(), next.attachments())) {
            steps.add(next.attachments() == null ? "移除整单附件面板" : "整单附件设置变更，" + (next.attachments().requiredOnSubmit() ? "提交时必传" : "提交时可选"));
        }
        if (!Objects.equals(plan.installed() == null ? null : plan.installed().dataPolicy(), next.dataPolicy())) {
            steps.add("数据范围变化，可能扩大或缩小访问范围。按角色控制的操作：" + (next.dataPolicy() == null ? "无" : String.join("、", next.dataPolicy().actions())));
        }
        if (next.numbering() != null) {
            if (plan.pendingNumberBinding()) {
                steps.add("发布登记后需在本环境绑定有效的默认编号规则");
            } else {
                steps.add("LOCAL".equals(next.numbering().source()) ? "保留本环境已绑定的默认编号规则" : "随版本登记编号规则，保留已用流水");
            }
        }
        steps.add(Objects.equals(plan.installed(), plan.next()) ? "内容与当前版本一致，不重复发布" : "发布版本 " + plan.nextVersion());
        return steps;
    }

    BillDesignEntity publish(Publication plan, BillEvolutionPlanner.Plan evolution) {
        check(plan.publicationIssues().isEmpty(), String.join("；", plan.publicationIssues()));
        var entity = plan.entity();
        // 发布时重新锁定草稿、核对版本和数据库现状。页面的预检结果不具有执行权。
        evolutions.execute(plan, evolution);
        if (entity != null) {
            // 只有正式发布才推进模板基线。选择全部保留本地值时，单据内容相同也应确认已处理的模板版。
            templates.adoptPending(entity.getId());
        }
        if (Objects.equals(plan.installed(), plan.next())) {
            return entity;
        }
        // 方案预检不创建草稿。首次安装在本事务内建立设计记录，升级则与发布指针一次更新。
        if (entity == null) {
            entity = save(plan.next(), null, null);
        } else {
            setDraft(entity, plan.next());
        }
        long actor = user.getUserId();
        long featureId = catalog.register(plan.next(), plan.appId(), entity.getFeatureId(), plan.installed(), actor);
        numbers.publish(plan.installed(), plan.next(), featureId, actor);
        entity.setFeatureId(featureId);
        entity.setPublishedVersion(entity.getPublishedVersion() + 1);
        entity.setUpdateUser(actor);
        jdbc.update("""
        INSERT INTO t_sys_bill_release(id,design_id,published_version,name,definition,create_user)
        VALUES(?,?,?,?,?,?)
        """, IdWorker.getId(), entity.getId(), entity.getPublishedVersion(), entity.getName(), codec.write(plan.next()), actor);
        store.release(entity, evolution.summary().fills());
        current(mapper.updateById(entity) == 1);
        return entity;
    }
}
