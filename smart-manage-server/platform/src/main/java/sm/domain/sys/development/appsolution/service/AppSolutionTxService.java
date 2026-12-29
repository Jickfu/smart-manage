package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.mapper.AppSolutionMapper;
import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class AppSolutionTxService {
    private final AppSolutionMapper mapper;
    private final SolutionLedger ledger;
    private final SolutionPlanner planner;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final SolutionArchive archive;
    private final JsonMapper json;
    private final CurrentUserContext user;

    public AppSolutionEntity save(SolutionSaveForm form) {
        SolutionChecks.identity(form.number(), form.name(), form.application());
        var selected = new Selection(form.bills(), form.rules());
        selected.verify(form.application());
        check(form.id() != null || form.version() == null, "新增方案不能指定并发版本");
        ledger.lock("number/" + form.number());
        AppSolutionEntity entity;
        if (form.id() == null) {
            check(ledger.installed(form.number()) == null, "当前编码已有安装记录，请使用其他方案编码");
            entity = new AppSolutionEntity();
            entity.setNumber(form.number());
            entity.setApplication(form.application());
            entity.setLineage(UUID.randomUUID().toString());
            entity.setVersion(0);
            entity.setCreateUser(user.getUserId());
        } else {
            entity = locked(form.id(), form.version());
            check(entity.getNumber().equals(form.number()) && entity.getApplication().equals(form.application()), "保存后不能更换方案编码或所属应用");
        }
        ledger.verifyOwnership(entity.getLineage(), selected);
        for (String key : selected.bills()) {
            bills.export(key);
        }
        for (String number : selected.rules()) {
            checkedRule(number, selected);
        }
        entity.setName(form.name());
        entity.setMembers(json.writeValueAsString(selected));
        entity.setUpdateUser(user.getUserId());
        try {
            current((form.id() == null ? mapper.insert(entity) : mapper.updateById(entity)) == 1);
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "方案编码已存在", exception);
        }
        return mapper.selectById(entity.getId());
    }

    private ConversionDelivery.Resource checkedRule(String number, Selection selected) {
        var rule = rules.find(number);
        check(rule != null && rule.item().version() > 0, "未找到已发布转换规则 " + number);
        check(selected.bills().contains(rule.item().sourceKey()) && selected.bills().contains(rule.item().targetKey()), "请同时选择规则两端的单据 " + number);
        return rule;
    }

    private AppSolutionEntity locked(Long id, Integer version) {
        check(id != null && version != null, "请选择已保存的方案");
        var entity = mapper.lock(id);
        current(entity != null && version.equals(entity.getVersion()));
        return entity;
    }

    public AppSolutionEntity publish(SolutionPublishForm form) {
        SolutionChecks.release(form.release());
        var entity = locked(form.id(), form.version());
        check(entity.getLatest() == null || SolutionChecks.compare(form.release(), entity.getLatest()) > 0, "新版本必须高于上一次发布版本");
        var selection = json.readValue(entity.getMembers(), Selection.class);
        rules.lock(Set.copyOf(selection.rules()));
        bills.lock(Set.copyOf(selection.bills()));
        var objects = new java.util.ArrayList<BillDelivery.Snapshot>();
        for (String key : selection.bills()) {
            objects.add(bills.export(key));
        }
        var conversions = new java.util.ArrayList<ConversionDelivery.Resource>();
        for (String number : selection.rules()) {
            conversions.add(checkedRule(number, selection));
        }
        String description = form.description() == null ? "" : form.description().strip();
        byte[] bytes = archive.create(entity, form.release(), description, objects, conversions);
        // 发布前用接收端相同的格式读取一次，检查清单、摘要、引用顺序、来源规则版本。
        var bundle = archive.parse(bytes);
        // 单据和规则可在另一个页签独立换版。持锁比对制品，避免把用户没看过的新版本冻结进方案。
        var members = bundle.manifest().members();
        check(form.versions() != null && form.versions().size() == members.size()
                && members.stream().allMatch(item -> Integer.valueOf(item.version()).equals(form.versions().get(item.key()))), "方案成员版本已变化，请刷新后重新确认");
        planner.ordered(bundle);
        for (var item : bundle.manifest().ofKind(SolutionPackage.BILL)) {
            check(!bundle.definition(item).path("workflowEnabled").asBoolean(false), "本期不支持交付已启用审批的单据 " + item.key());
        }
        ledger.verifyOwnership(entity.getLineage(), selection);
        ledger.record(bundle.manifest(), bundle.manifest().members().stream()
                .map(item -> new Baseline(item.kind(), item.key(), item.version(), item.digest())).toList());
        ledger.freeze(entity.getId(), bundle, bytes);
        entity.setLatest(form.release());
        entity.setUpdateUser(user.getUserId());
        current(mapper.updateById(entity) == 1);
        return mapper.selectById(entity.getId());
    }

    public SolutionRunVO install(SolutionPackage bundle, String planId, String requestId) {
        ledger.lock("request/" + requestId);
        var existing = ledger.existing(requestId, planId, bundle.digest());
        if (existing != null) {
            return existing;
        }
        var manifest = bundle.manifest();
        ledger.lock("number/" + manifest.number());
        ledger.lock("lineage/" + manifest.lineage());
        // 物理表前缀由领域确定。同领域不同应用的两个包也可能争用多个新表名。
        ledger.lock("domain/" + manifest.application().split("\\.")[0]);
        planner.lock(bundle);
        var plan = planner.plan(bundle);
        check(plan.view().issues().isEmpty(), String.join("；", plan.view().issues()));
        check(planId.equals(plan.view().planId()), "安装目标或依赖已变化，请重新预检");
        if (plan.previous() != null && plan.previous().release().equals(manifest.release())) {
            return ledger.append(bundle, requestId, planId, "UNCHANGED", "已安装相同版本，无需写入", plan.view().items());
        }
        for (var design : plan.bills()) {
            bills.install(design);
        }
        for (var conversion : plan.rules()) {
            rules.install(conversion.source(), conversion.plan());
        }
        ledger.record(manifest, plan.baseline());
        var run = ledger.append(bundle, requestId, planId, "SUCCESS", plan.previous() == null ? "方案安装成功" : "方案升级成功", plan.view().items());
        ledger.activate(manifest, requestId, plan.previous());
        return run;
    }

    /** 主事务回滚后再登记失败。提交结果不明时先按原请求查账，避免覆盖已成功的记录。 */
    public SolutionRunVO failure(SolutionPackage bundle, String planId, String requestId, String message) {
        ledger.lock("request/" + requestId);
        var existing = ledger.existing(requestId, planId, bundle.digest());
        if (existing != null) {
            return existing;
        }
        String reason = message.length() > 700 ? message.substring(0, 700) : message;
        return ledger.append(bundle, requestId, planId, "FAILED", reason, List.of());
    }
}
