package sm.domain.sys.development.appsolution.service;

import java.util.HashMap;
import java.util.List;
import java.util.TreeSet;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Status;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Step;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowDevelopment;
import sm.system.workflow.WorkflowInstallation;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class ApplicationReleaseTxService {
    private final ReleasePlanStore store;
    private final ReleasePlanner planner;
    private final ReleaseCatalog catalog;
    private final SolutionLedger ledger;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final ReportDelivery reports;
    private final sm.domain.sys.development.billprint.contract.PrintDelivery prints;
    private final DirectoryCatalog directories;
    private final DirectoryWriter writer;
    private final ReleaseGroups groups;
    private final ObjectProvider<WorkflowInstallation> bindings;
    private final ObjectProvider<WorkflowDevelopment> workflows;

    public ApplicationReleaseVO save(ApplicationReleaseForm form) {
        SolutionChecks.releasePlan(form);
        int revision = 1;
        if (form.id() != null) {
            var last = store.get(form.id(), true).view();
            current(last.status() != Status.SUCCESS && form.version() != null && last.version() == form.version()
                    && form.mode() == last.mode() && form.application().equals(last.application()));
            revision = last.version() + 1;
        }
        return store.put(new ApplicationReleaseVO(form.id() == null ? IdWorker.getId() : form.id(), revision, form.mode(), form.application(),
                form.target(), form.name(), Status.DRAFT, form.items(), List.of(), List.of(), "已暂存，请预检"), null);
    }

    public ApplicationReleaseVO inspect(ApplicationReleaseForm.Check form) {
        ledger.limitLockWait();
        var view = store.get(form.id(), true).view();
        current(view.version() == form.version() && view.status() != Status.SUCCESS);
        try {
            var batch = planner.prepare(view);
            if (!batch.issues().isEmpty()) {
                return store.put(view.next(Status.DRAFT, List.of(String.join("；", batch.issues())), batch.steps(), "请处理预检问题"), null);
            }
            return store.put(view.next(Status.CHECKED, List.of(), batch.steps(), "预检通过，执行时将重新核对版本和权限"), batch.evidence());
        } catch (BizException failure) {
            return store.put(view.next(Status.DRAFT, List.of(failure.getMsg()), List.of(), "请处理预检问题"), null);
        }
    }

    public ApplicationReleaseVO execute(ApplicationReleaseForm.Execute form, PublicationAttempt<Step> attempt) {
        ledger.limitLockWait();
        var record = store.get(form.id(), true);
        var prior = store.prior(form);
        if (prior != null) {
            return prior;
        }
        var view = record.view();
        current(view.version() == form.version() && view.status() == Status.CHECKED);
        ReleaseAccess.authorize(view);
        lock(view);
        var batch = planner.prepare(view);
        SolutionChecks.check(batch.issues().isEmpty(), String.join("；", batch.issues()));
        SolutionChecks.check(batch.evidence().equals(record.evidence()), "来源、目标或依赖已变化，请重新预检");
        attempt.verified(batch.steps());
        apply(view, batch, attempt);
        attempt.writing("登记发布回执");
        String message = batch.selection().copying() ? "已创建开发中应用，请核对投用条件" : "本批资源已发布";
        return store.finish(form, view.next(Status.SUCCESS, List.of(), batch.steps(), message));
    }

    // 和方案安装保持相同的加锁顺序。跨应用复制同时保留来源和目标身份。
    private void lock(ApplicationReleaseVO view) {
        var applications = new TreeSet<>(List.of(view.application(), view.target()));
        applications.stream().map(key -> key.split("\\.")[0]).distinct().sorted().forEach(key -> ledger.lock("domain/" + key));
        applications.stream().map(key -> key.split("\\.")[1]).distinct().sorted().forEach(key -> ledger.lock("app/" + key));
        var source = catalog.load(view.application(), view.mode());
        var selection = ReleaseSelection.of(view, source);
        rules.lock(selection.lockKeys(Kind.RULE));
        // 单独发布报表会先取所属首页锁。目标应用排在来源之前时也不能先持有来源报表再等来源首页。
        var pages = selection.lockKeys(Kind.REPORT);
        for (String application : applications) {
            reports.lock(pages.stream().filter(key -> key.startsWith(application + ".")).collect(java.util.stream.Collectors.toSet()), application);
        }
        var keys = selection.lockKeys(Kind.BILL);
        for (var item : selection.items(Kind.BILL)) {
            for (var ref : selection.resource(item).dependencies()) {
                keys.add(ref.substring("BILL:".length()));
            }
        }
        bills.lock(keys);
        for (String key : applications) {
            var app = directories.target(key, true);
            if (app.appId() != null) {
                directories.menus(app.appId(), true);
            }
        }
        var installation = bindings.getIfAvailable();
        if (installation != null) {
            installation.lock(keys, selection.lockKeys(Kind.FLOW));
        }
    }

    private void apply(ApplicationReleaseVO view, ReleasePlanner.Batch batch, PublicationAttempt<Step> attempt) {
        boolean copy = batch.selection().copying();
        if (copy) {
            attempt.writing("创建应用");
        }
        Long appId = copy ? writer.createIndependent(batch.directory(), batch.target()) : batch.target().appId();
        for (var design : batch.objects().values()) {
            attempt.writing("发布单据 " + design.descriptor().objectKey());
            if (copy) {
                bills.install(design);
            } else {
                bills.publishDraft(design);
            }
        }
        for (var conversion : batch.conversions()) {
            attempt.writing("发布转换规则 " + conversion.plan().number());
            if (copy) {
                rules.install(conversion.source(), conversion.plan());
            } else {
                rules.publishDraft(conversion.source(), conversion.plan());
            }
        }
        for (var page : batch.pages()) {
            attempt.writing("发布报表 " + page.definition().reportKey());
            if (copy) {
                reports.install(page);
            } else {
                reports.publishDraft(page);
            }
        }
        for (var template : batch.templates()) {
            attempt.writing("发布打印模板 " + template.definition().key());
            if (copy) {
                prints.install(template);
            } else {
                prints.publishDraft(template);
            }
        }
        if (batch.home() != null) {
            attempt.writing("发布首页");
            if (copy) {
                reports.installHome(view.target(), batch.home());
            } else {
                reports.publishHomeDraft(view.application(), batch.home());
            }
        }
        var flowIds = new HashMap<String, String>();
        for (var flow : batch.flows()) {
            attempt.writing("发布流程 " + flow.code());
            flowIds.put(flow.sourceId(), workflows.getObject().publish(flow));
        }
        if (copy) {
            attempt.writing("复制菜单和分组");
            writer.copyMenus(view.target(), batch.directory(), appId);
            groups.copy(view.target(), batch, flowIds);
        }
    }

    // 写入事务结束后单独记失败。已成功、重试或已被其他人编辑的计划不被覆盖。
    public ApplicationReleaseVO failure(ApplicationReleaseForm.Execute form, PublicationAttempt<Step> attempt, String message) {
        ledger.limitLockWait();
        var view = store.get(form.id(), true).view();
        var prior = store.prior(form);
        if (prior != null) {
            return prior;
        }
        current(view.version() == form.version() && view.status() == Status.CHECKED);
        return store.finish(form, view.next(Status.FAILED, List.of(message), attempt.steps().isEmpty() ? view.steps() : attempt.steps(), attempt.failed()));
    }
}
