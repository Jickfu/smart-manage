package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillDesignTxService {
    private final BillDesignMapper mapper;
    private final BillTableStore tables;
    private final BillCatalogWriter catalog;
    private final BillPlugins plugins;
    private final CodeBillCatalog codeBills;
    private final BillReferences references;
    private final BillObjectDefinitions definitions;
    private final BillApprovalStore approvals;
    private final CurrentUserContext user;
    private final BillDefinitionCodec codec;
    private final JdbcTemplate jdbc;
    private final List<BillPublicationGuard> guards;

    public List<BillCatalogVO.App> apps() {
        return catalog.apps();
    }

    public BillDesignEntity save(BillDesignForm request) {
        var model = request.definition();
        BillChecks.draft(model);
        codeBills.requireAvailable(model.objectKey());
        String draft = codec.write(model);
        check(draft.length() <= 1_000_000, "单据设计内容过大");
        var entity = mapper.lockDesign(model.objectKey());
        if (entity == null) {
            current(request.version() == null);
            long appId = catalog.application(model.objectKey());
            catalog.checkNew(model.objectKey(), appId);
            entity = new BillDesignEntity();
            entity.setObjectKey(model.objectKey());
            entity.setPublishedVersion(0);
            entity.setVersion(0);
            entity.setCreateUser(user.getUserId());
        } else {
            current(entity.getVersion().equals(request.version()));
        }
        entity.setName(model.name());
        entity.setDraft(draft);
        entity.setUpdateUser(user.getUserId());
        if (entity.getId() == null) {
            current(mapper.insert(entity) == 1);
        } else {
            current(mapper.updateById(entity) == 1);
        }
        return entity;
    }

    private record Plan(BillDesignEntity entity, long appId, BillDefinitionForm installed, BillDefinitionForm next) {
    }
    private Plan prepare(BillDesignForm request) {
        var entity = mapper.lockDesign(request.objectKey());
        current(entity != null && entity.getVersion().equals(request.version()));
        var model = codec.read(entity.getDraft());
        BillChecks.publish(model);
        codeBills.requireAvailable(model.objectKey());
        plugins.validate(model);
        references.checkCategories(model);
        definitions.checkReferences(model);
        // 物理表即使被运维误删，其他对象也不得借空出的名称取得其管理权。
        catalog.checkOwnership(model, entity.getFeatureId());
        long appId = catalog.application(model.objectKey());
        BillDefinitionForm installed = null;
        if (entity.getPublishedVersion() == 0) {
            catalog.checkNew(model.objectKey(), appId);
        } else {
            String previous = mapper.release(entity.getId(), entity.getPublishedVersion());
            check(previous != null, "已发布定义不存在，请核对发布记录");
            installed = codec.read(previous);
            if (!installed.equals(model)) {
                approvals.requirePublishable(installed, model);
            }
            var next = BillDescriptors.published(model, entity.getPublishedVersion() + 1);
            guards.forEach(guard -> guard.validate(next));
        }
        return new Plan(entity, appId, installed, model);
    }

    public List<String> plan(BillDesignForm request) {
        var plan = prepare(request);
        var steps = new ArrayList<>(tables.plan(plan.installed(), plan.next()));
        if (plan.installed() == null) {
            steps.add("登记功能、菜单与操作权限，不自动给角色授权");
        }
        steps.add(Objects.equals(plan.installed(), plan.next()) ? "内容与当前版本一致，不重复发布" : "发布版本 " + (plan.entity().getPublishedVersion() + 1));
        return steps;
    }

    public BillDesignEntity publish(BillDesignForm request) {
        var plan = prepare(request);
        var entity = plan.entity();
        // 发布时重新锁定草稿、核对版本和数据库现状。页面的预检结果不具有执行权。
        tables.install(plan.installed(), plan.next());
        if (Objects.equals(plan.installed(), plan.next())) {
            return entity;
        }
        long actor = user.getUserId();
        long featureId = catalog.register(plan.next(), plan.appId(), entity.getFeatureId(), plan.installed(), actor);
        entity.setFeatureId(featureId);
        entity.setPublishedVersion(entity.getPublishedVersion() + 1);
        entity.setUpdateUser(actor);
        jdbc.update("""
        INSERT INTO t_sys_bill_release(id,design_id,published_version,name,definition,create_user)
        VALUES(?,?,?,?,?,?)
        """, IdWorker.getId(), entity.getId(), entity.getPublishedVersion(), entity.getName(), codec.write(plan.next()), actor);
        current(mapper.updateById(entity) == 1);
        return entity;
    }
}
