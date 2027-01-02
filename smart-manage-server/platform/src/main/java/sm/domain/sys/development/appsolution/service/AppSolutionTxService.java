package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.mapper.AppSolutionMapper;
import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.common.PublicationLimits;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery.Published;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class AppSolutionTxService {
    private final WorkspaceGrouping grouping;
    private final AppSolutionMapper mapper;
    private final SolutionLedger ledger;
    private final SolutionPlanner planner;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final ReportDelivery reports;
    private final SolutionArchive archive;
    private final SolutionWorkflows workflows;
    private final DirectoryPublication directories;
    private final JsonMapper json;
    private final CurrentUserContext user;
    private final PrintDelivery prints;

    /** 制品解包和格式检查已在事务外完成。回填预检需要在同一事务内核对单头、分录和引用。 */
    public SolutionPlanVO plan(SolutionPackage bundle) {
        return planner.plan(bundle).view();
    }

    public AppSolutionEntity save(SolutionSaveForm form) {
        SolutionChecks.identity(form.number(), form.name(), form.application());
        var selected = new Selection(form.bills(), form.rules(), form.flows(), form.reports(), form.prints());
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
        ledger.verifyDraft(entity.getLineage(), selected);
        for (String key : selected.bills()) {
            bills.export(key);
        }
        for (String number : selected.rules()) {
            checkedRule(number, selected);
        }
        selectedReports(selected);
        selectedPrints(selected, false);
        workflows.selected(selected);
        entity.setName(form.name());
        entity.setMembers(json.writeValueAsString(selected));
        entity.setUpdateUser(user.getUserId());
        try {
            current((form.id() == null ? mapper.insert(entity) : mapper.updateById(entity)) == 1);
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "方案编码已存在", exception);
        }
        if (form.workspaceGroupId() != null) {
            check(form.id() == null, "已保存方案请从应用开发调整分组");
            grouping.assign(entity.getApplication(), "SOLUTION", entity.getId().toString(), form.workspaceGroupId());
        }
        return mapper.selectById(entity.getId());
    }

    private ConversionDelivery.Resource checkedRule(String number, Selection selected) {
        var rule = rules.find(number);
        check(rule != null && rule.item().version() > 0, "未找到已发布转换规则 " + number);
        for (String endpoint : java.util.List.of(rule.item().sourceKey(), rule.item().targetKey())) {
            check(selected.bills().contains(endpoint) != rule.externalCodes().containsKey(endpoint), "请同时选择规则两端的设计单据，代码单据只作外部依赖 " + number);
        }
        return rule;
    }

    private List<PrintDelivery.Published> selectedPrints(Selection selected, boolean lock) {
        return selected.prints().stream().map(key -> {
            var print = prints.findPublished(key, lock);
            check(print != null, "未找到已发布打印模板 " + key);
            var template = print.definition();
            check((template.report() ? selected.reports() : selected.bills()).contains(template.sourceKey()), "请同时选入模板来源 " + template.sourceKey());
            return print;
        }).toList();
    }

    private List<Published<ReportDefinition>> selectedReports(Selection selected) {
        if (selected.reports().isEmpty()) {
            return List.of();
        }
        return selected.reports().stream().map(key -> {
            var report = reports.find(key);
            check(report != null && report.version() > 0, "未找到已发布报表 " + key);
            var lines = report.definition().lines();
            boolean chain = lines != null && lines.chain();
            check(!chain || selected.rules().contains(lines.ruleNumber()), "请同时选择报表依赖的分次规则 " + key);
            if (!selected.bills().contains(report.definition().objectKey())) {
                check(lines != null, "请同时选择报表 " + key + " 的源单据 " + report.definition().objectKey());
                reports.codeSource(report.definition());
            }
            return report;
        }).toList();
    }

    private AppSolutionEntity locked(Long id, Integer version) {
        check(id != null && version != null, "请选择已保存的方案");
        var entity = mapper.lock(id);
        current(entity != null && version.equals(entity.getVersion()));
        return entity;
    }

    public AppSolutionEntity publish(SolutionPublishForm form) {
        SolutionChecks.release(form.release());
        ledger.limitLockWait();
        try {
            return freeze(form);
        } catch (CannotAcquireLockException busy) {
            throw new BizException(ResultEnum.DATA_CONFLICT, PublicationLimits.LOCK_MESSAGE, busy);
        }
    }

    private AppSolutionEntity freeze(SolutionPublishForm form) {
        var entity = locked(form.id(), form.version());
        check(entity.getLatest() == null || SolutionChecks.compare(form.release(), entity.getLatest()) > 0, "新版本必须高于上一次发布版本");
        var selection = json.readValue(entity.getMembers(), Selection.class);
        rules.lock(Set.copyOf(selection.rules()));
        reports.lock(Set.copyOf(selection.reports()), form.directoryDigest() == null ? null : entity.getApplication());
        bills.lock(Set.copyOf(selection.bills()));
        var directory = directories.freeze(entity, selection, form.directoryDigest());
        var objects = new java.util.ArrayList<BillDelivery.Snapshot>();
        for (String key : selection.bills()) {
            objects.add(bills.export(key));
        }
        var conversions = new java.util.ArrayList<ConversionDelivery.Resource>();
        for (String number : selection.rules()) {
            conversions.add(checkedRule(number, selection));
        }
        String description = form.description() == null ? "" : form.description().strip();
        byte[] bytes = archive.create(entity, form.release(), description, objects, conversions, workflows.export(selection, objects, conversions),
                directory.directory(), selectedReports(selection), directory.home(), SolutionMigrations.history(bills, objects), selectedPrints(selection, true));
        // 发布前用接收端相同的格式读取一次，检查清单、摘要、引用顺序、来源规则版本。
        var bundle = archive.parse(bytes);
        // 单据和规则可在另一个页签独立换版。持锁比对制品，避免把用户没看过的新版本冻结进方案。
        // 首页及其版本随目录摘要一起确认，不要求客户端另造一个手选成员。
        var members = bundle.manifest().members().stream().filter(item -> !SolutionPackage.HOME.equals(item.kind())).toList();
        check(form.versions() != null && form.versions().size() == members.size()
                && members.stream().allMatch(item -> Integer.valueOf(item.version()).equals(form.versions().get(bundle.manifest().confirmationKey(item)))), "方案成员版本已变化，请刷新后重新确认");
        planner.ordered(bundle);
        ledger.verifyOwnership(bundle.manifest());
        ledger.record(bundle.manifest(), bundle.manifest().members().stream()
                .map(item -> new Baseline(item.kind(), item.key(), item.version(), item.digest())).toList());
        ledger.freeze(entity.getId(), bundle, bytes);
        entity.setLatest(form.release());
        entity.setUpdateUser(user.getUserId());
        current(mapper.updateById(entity) == 1);
        return mapper.selectById(entity.getId());
    }
}
