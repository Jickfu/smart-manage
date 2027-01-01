package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;
import java.util.TreeSet;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.BindingForm;
import sm.domain.workflow.process.flow.model.form.DesignDeleteForm;
import sm.domain.workflow.process.flow.model.form.DesignForm;
import sm.domain.workflow.process.flow.model.form.PublishForm;
import sm.domain.workflow.process.flow.model.form.ReleaseAuthorizationForm;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowInstallation;

import static sm.domain.workflow.process.flow.service.DesignService.require;
import static sm.domain.workflow.process.flow.service.DesignService.scope;
import static sm.domain.workflow.process.flow.service.FlowRules.affected;
import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.expected;
import static sm.domain.workflow.process.flow.service.FlowRules.text;
import static sm.domain.workflow.process.flow.service.FlowRules.validate;

/** 设计器和应用方案共用的流程发布与适用方案写入逻辑。事务由各自的业务入口持有。 */
@Component
@RequiredArgsConstructor
class DesignWriter {
    private final DesignMapper designs;
    private final ReleaseMapper releases;
    private final BindingMapper bindings;
    private final CurrentUserContext current;
    private final BusinessDirectory businesses;
    private final OrgReferenceReader orgs;
    private final FlowPrivilegeService privilege;
    private final FeaturePathReader features;

    DesignEntity save(DesignForm form) {
        boolean create = form.getId() == null;
        String code = text(form.getCode(), "流程编码", 80);
        designs.lockCode(code);
        var design = create ? new DesignEntity() : require(designs.selectById(form.getId()));
        var provider = businesses.requireDesign(form.getBusinessType());
        if (create) {
            check(features.lockVisibleFeature(provider.featureKey()), "业务单据已从目录中隐藏，请重新选择");
            design.setCode(code);
            design.setBusinessType(provider.key());
            design.setPublishedVersion(0);
            design.setVersion(0);
        } else {
            expected(design.getVersion(), form.getVersion());
            check(design.getCode().equals(code) && design.getBusinessType().equals(provider.key()), "保存后不能更换业务单据或编码");
        }
        // 即使新稿含脚本也要先识别原稿的格式，防止旧客户端覆盖未知版本。
        boolean restrictedOriginal = !create && FlowGraph.restricted(design.getModel());
        String model = FlowGraph.draftModel(form.getModel());
        if (FlowGraph.restricted(model) || restrictedOriginal) {
            privilege.reviewDraft(model);
        } else {
            FlowGraph.validateStructure(model);
        }
        design.setName(text(form.getName(), "流程名称", 120));
        design.setModel(model);
        design.setUpdateTime(LocalDateTime.now());
        affected(create ? designs.insert(design) : designs.updateById(design));
        return design;
    }

    void delete(DesignDeleteForm form) {
        var design = require(designs.selectById(form.id()));
        designs.lockCode(design.getCode());
        expected(design.getVersion(), form.version());
        check(design.getPublishedVersion() == 0, "已发布过的流程不能删除");
        if (FlowGraph.restricted(design.getModel())) {
            privilege.reviewDraft(design.getModel());
        }
        // 发布先更新同一条定义再写入版本，条件删除和发布、保存只能有一方成功。
        affected(designs.delete(new LambdaQueryWrapper<DesignEntity>().eq(DesignEntity::getId, form.id())
                .eq(DesignEntity::getVersion, form.version()).eq(DesignEntity::getPublishedVersion, 0)));
    }

    DesignEntity preparePublication(PublishForm form) {
        var design = require(designs.selectById(form.id()));
        designs.lockCode(design.getCode());
        expected(design.getVersion(), form.version());
        return design;
    }

    ReleaseEntity publish(DesignEntity design) {
        return publish(design, true);
    }

    static void requireDeliveryTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("流程交付必须参与应用方案或协同发布的写事务");
        }
    }

    /** 方案安装和本地协同发布均须按真实目录复核。只有已核准安装才允许随新版本签发授权。 */
    ReleaseEntity publishCandidate(DeliveryBaseline.Current current, WorkflowInstallation.Plan plan, boolean authorize) {
        check(current.version() == plan.previousVersion() && (current.design() == null) == (plan.previousVersion() == 0),
                "目标流程 " + plan.code() + " 已变化，请重新核对");
        ReleaseEntity release;
        if (plan.version() == current.version()) {
            // 旧发布快照仍可读取，不代表它直连的单据和服务版本仍有效。
            var publication = privilege.publication(businesses.requireDesign(plan.business()), plan.model());
            check(FlowRules.read(plan.publication()).equals(FlowRules.read(publication)), "流程 " + plan.code() + " 的单据或服务依赖已变化");
            release = current.release();
        } else {
            var form = new DesignForm();
            if (current.design() != null) {
                form.setId(current.design().getId());
                form.setVersion(current.design().getVersion());
            }
            form.setCode(plan.code());
            form.setName(plan.name());
            form.setBusinessType(plan.business());
            form.setModel(plan.model());
            var design = save(form);
            release = publish(preparePublication(new PublishForm(design.getId(), design.getVersion())), authorize);
        }
        check(release != null && release.getPublishedVersion() == plan.version() && plan.name().equals(release.getName())
                && plan.business().equals(release.getBusinessType()) && FlowRules.read(plan.publication()).equals(FlowRules.read(release.getModel())),
                "流程 " + plan.code() + " 的实际发布结果与核准计划不符");
        return release;
    }

    private ReleaseEntity publish(DesignEntity design, boolean authorize) {
        var provider = businesses.requireDesign(design.getBusinessType());
        var release = new ReleaseEntity();
        design.setModel(FlowGraph.draftModel(design.getModel()));
        if (FlowGraph.restricted(design.getModel())) {
            if (authorize) {
                privilege.approvePublication(provider, design.getModel(), release, current.getUserId());
            } else {
                release.setModel(privilege.publication(provider, design.getModel()));
                release.setAutomationAuthorized(false);
            }
        } else {
            release.setModel(new FlowGraph(provider, design.getModel()).publication());
        }
        design.setPublishedVersion(design.getPublishedVersion() + 1);
        design.setUpdateTime(LocalDateTime.now());
        affected(designs.updateById(design));
        release.setDefinitionId(design.getId());
        release.setCreatorId(current.getUserId());
        release.setName(design.getName());
        release.setCode(design.getCode());
        release.setBusinessType(design.getBusinessType());
        release.setUpdateTime(design.getUpdateTime());
        release.setVersion(0);
        release.setPublishedVersion(design.getPublishedVersion());
        affected(releases.insert(release));
        return release;
    }

    void authorize(ReleaseAuthorizationForm form) {
        var release = require(releases.selectById(form.id()));
        bindings.lockBusiness(release.getBusinessType());
        expected(release.getVersion(), form.version());
        check(FlowGraph.restricted(release.getModel()), "该版本不含脚本、业务服务或变量消息模板");
        check(form.enabled() != null && !form.enabled().equals(release.getAutomationAuthorized()), "请选择新的授权状态");
        if (form.enabled()) {
            FlowGraph.released(businesses.requireDesign(release.getBusinessType()), release.getModel(), businesses::require);
        }
        release.setAutomationAuthorized(form.enabled());
        release.setAuthorizationUserId(current.getUserId());
        release.setAuthorizationTime(LocalDateTime.now());
        release.setAuthorizationReason(text(form.reason(), "变更原因", 500));
        affected(releases.updateById(release));
    }

    record SavedBinding(BindingEntity item, Boolean authorized) {
    }

    SavedBinding saveBinding(BindingForm form) {
        boolean create = form.getId() == null;
        var item = create ? new BindingEntity() : require(bindings.selectById(form.getId()));
        if (create) {
            item.setVersion(0);
            item.setEnabled(false);
        } else {
            expected(item.getVersion(), form.getVersion());
            scope(current, item);
            check(!item.getEnabled(), "请先停用方案，再调整版本或适用条件");
            var original = require(releases.selectById(item.getReleaseId()));
            if (!original.getId().equals(form.getReleaseId()) && FlowGraph.restricted(original.getModel())) {
                privilege.reviewDraft(original.getModel());
            }
        }
        var release = require(releases.selectById(form.getReleaseId()));
        check(release.getDefinitionId().equals(form.getDefinitionId()), "流程版本不属于该定义");
        // 现场方案允许换绑其他业务，按与批量安装相同的业务键顺序互斥。
        var keys = new TreeSet<String>();
        keys.add(release.getBusinessType());
        if (!create) {
            keys.add(item.getBusinessType());
        }
        keys.forEach(bindings::lockBusiness);
        // 既有方案允许调整同一流程的版本及条件；换绑新流程时复核当前目录。
        if (create || !release.getDefinitionId().equals(item.getDefinitionId())) {
            var provider = businesses.requireDesign(release.getBusinessType());
            check(features.lockVisibleFeature(provider.featureKey()), "流程所属业务已从目录中隐藏，请重新选择");
        }
        if (FlowGraph.restricted(release.getModel())) {
            privilege.reviewRelease(businesses.requireDesign(release.getBusinessType()), release, false);
        }
        item.setName(text(form.getName(), "方案名称", 120));
        item.setDefinitionId(release.getDefinitionId());
        item.setReleaseId(release.getId());
        item.setBusinessType(release.getBusinessType());
        item.setDefinitionName(release.getName());
        item.setPublishedVersion(release.getPublishedVersion());
        item.setOrgId(form.getOrgId());
        item.setIncludeChildren(form.getOrgId() != null && Boolean.TRUE.equals(form.getIncludeChildren()));
        scope(current, item);
        item.setOrgName(form.getOrgId() == null ? "全部组织" : orgs.requireAvailable(form.getOrgId()).name());
        check(form.getPriority() != null, "请填写方案优先级");
        item.setPriority(form.getPriority());
        item.setCondition(form.getCondition());
        item.setUpdateTime(LocalDateTime.now());
        validateBinding(item);
        affected(create ? bindings.insert(item) : bindings.updateById(item));
        recordChange(item, create ? "CREATE" : "EDIT");
        return new SavedBinding(item, release.getAutomationAuthorized());
    }

    BindingEntity enable(BindingEnableForm form) {
        var item = require(bindings.selectById(form.id()));
        bindings.lockBusiness(item.getBusinessType());
        scope(current, item);
        expected(item.getVersion(), form.version());
        check(form.enabled() != null, "请指定启停状态");
        check(!form.enabled().equals(item.getEnabled()), "方案已处于目标状态，请刷新后再操作");
        var release = require(releases.selectById(item.getReleaseId()));
        if (form.enabled()) {
            var provider = businesses.requireDesign(release.getBusinessType());
            if (FlowGraph.restricted(release.getModel())) {
                privilege.reviewRelease(provider, release, true);
            } else {
                FlowGraph.released(provider, release.getModel(), businesses::require);
            }
            if (item.getOrgId() != null) {
                orgs.requireAvailable(item.getOrgId());
            }
            validateBinding(item);
        } else if (FlowGraph.restricted(release.getModel())) {
            // 停用同样需要管理员，但业务已移除、组织停用或版本授权收回时仍允许停止接单。
            privilege.reviewDraft(release.getModel());
        }
        item.setEnabled(form.enabled());
        item.setUpdateTime(LocalDateTime.now());
        affected(bindings.updateById(item));
        recordChange(item, form.enabled() ? "ENABLE" : "DISABLE");
        return item;
    }

    private void recordChange(BindingEntity item, String operation) {
        affected(bindings.appendHistory(IdWorker.getId(), item.getId(), item.getVersion(), operation, current.getUserId()));
    }

    private void validateBinding(BindingEntity item) {
        if (item.getCondition() == null || item.getCondition().isBlank()) {
            item.setCondition(null);
        } else {
            var provider = businesses.requireDesign(item.getBusinessType());
            var condition = FlowRules.readCondition(item.getCondition());
            validate(condition, provider.conditionFields(), provider.detailFields(), 0);
            item.setCondition(FlowRules.write(condition));
        }
    }
}
