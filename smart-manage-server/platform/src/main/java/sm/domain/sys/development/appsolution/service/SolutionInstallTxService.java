package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appsolution.mapper.SolutionCandidateMapper;
import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.SolutionInstallService.Command;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowInstallation;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.FLOW;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.APPROVED;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.INSTALLED;

/** 目标端单据、转换、报表、首页、流程和安装账本共用一次数据库提交。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class SolutionInstallTxService {
    private final SolutionLedger ledger;
    private final SolutionPlanner planner;
    private final BillDelivery bills;
    private final ConversionDelivery rules;
    private final SolutionCandidateMapper candidates;
    private final SolutionReviewer reviewer;
    private final ObjectProvider<WorkflowInstallation> workflows;
    private final CurrentUserContext user;
    private final DirectoryWriter directories;
    private final DirectoryLedger directoryLedger;
    private final ReportDelivery reports;
    private final PrintDelivery prints;

    public SolutionRunVO install(Command command, PublicationAttempt<SolutionStepVO> attempt) {
        var existing = lockRequest(command);
        if (existing != null) {
            return existing;
        }
        var bundle = command.bundle();
        var manifest = bundle.manifest();
        ledger.lock("number/" + manifest.number());
        ledger.lock("lineage/" + manifest.lineage());
        // 物理表前缀由领域确定。同领域不同应用的两个包也可能争用多个新表名。
        ledger.lock("domain/" + manifest.application().split("\\.")[0]);
        if (manifest.directory() != null) {
            ledger.lock("app/" + manifest.application().split("\\.")[1]);
        }
        planner.lock(bundle);
        var approval = command.candidate() == null ? null : verifyApproval(command);
        var plan = approval == null ? planner.plan(bundle) : approval.evaluation().review().plan();
        check(plan.view().issues().isEmpty(), String.join("；", plan.view().issues()));
        check(approval != null || command.planId().equals(plan.view().planId()), "安装目标或依赖已变化，请重新预检");
        if (plan.previous() != null && plan.previous().release().equals(manifest.release())) {
            return ledger.append(bundle, command.requestId(), command.planId(), "UNCHANGED", "已安装相同版本，无需写入", plan.view().items());
        }
        var directory = plan.directory();
        if (directory != null && directory.view().create()) {
            check(approval != null && directory.view().activate() || command.createApplication(), "请确认首次创建目标应用");
        }
        attempt.verified(plan.view().items());
        if (directory != null) {
            attempt.writing("更新应用目录");
        }
        Long appId = directory == null ? null : directories.begin(manifest, directory);
        for (var design : plan.bills()) {
            attempt.writing("安装单据 " + design.descriptor().objectKey());
            bills.install(design);
        }
        for (var conversion : plan.rules()) {
            attempt.writing("安装转换规则 " + conversion.plan().number());
            rules.install(conversion.source(), conversion.plan());
        }
        for (var report : plan.reports()) {
            attempt.writing("安装报表 " + report.definition().reportKey());
            reports.install(report);
        }
        for (var template : plan.prints()) {
            attempt.writing("安装打印模板 " + template.definition().key());
            prints.install(template);
        }
        if (plan.home() != null) {
            attempt.writing("安装首页");
            reports.installHome(manifest.application(), plan.home());
        }
        var baseline = new ArrayList<>(plan.baseline());
        if (approval != null) {
            attempt.writing("安装流程和切换审批");
        }
        var items = approval == null ? plan.view().items() : approval.install(baseline);
        if (directory != null) {
            attempt.writing("应用菜单");
        }
        var installed = directory == null ? null : directories.finish(manifest, directory, appId);
        attempt.writing("登记安装回执");
        ledger.record(manifest, baseline);
        var run = ledger.append(bundle, command.requestId(), command.planId(), "SUCCESS", plan.previous() == null ? "方案安装成功" : "方案升级成功", items);
        if (installed != null) {
            directoryLedger.append(command.requestId(), manifest.directory(), installed);
        }
        ledger.activate(manifest, command.requestId(), plan.previous());
        if (approval != null) {
            var entity = approval.entity();
            entity.setStatus(INSTALLED);
            entity.setRequestId(command.requestId());
            entity.setUpdateUser(user.getUserId());
            current(candidates.updateById(entity) == 1);
        }
        return run;
    }

    private Approval verifyApproval(Command command) {
        var request = command.candidate();
        var entity = SolutionReviewChecks.require(candidates.lock(request.id()), request.version());
        check(APPROVED.equals(entity.getStatus()) && request.reviewId().equals(entity.getReviewId())
                && entity.getReviewerId().equals(user.getUserId()), "请由核准人安装已核准的候选");
        var workflow = workflows.getIfAvailable();
        check(workflow != null, "未安装工作流领域，无法切换审批");
        var selection = command.bundle().manifest().selection();
        workflow.lock(Set.copyOf(selection.bills()), selection.flows().stream().map(flow -> flow.key()).collect(Collectors.toSet()));
        var evaluation = reviewer.stored(entity, command.bundle());
        var issues = evaluation.review().plan().view().issues();
        check(issues.isEmpty(), "核准依据已失效，请重新核对。" + String.join("；", issues));
        check(request.reviewId().equals(reviewer.confirmation(entity, evaluation)), "目标环境或审核设置已变化，请重新核对并核准");
        return new Approval(entity, evaluation, workflow);
    }

    /** 流程由工作流领域按真实发布目录落地。实际版本与核准计划不一致时，连同已写入的单据与规则一起回滚。 */
    private record Approval(SolutionCandidateEntity entity, SolutionReviewer.Evaluation evaluation, WorkflowInstallation workflow) {
        List<SolutionStepVO> install(List<Baseline> baseline) {
            var review = evaluation.review();
            var plans = review.assessment().plans();
            var installed = workflow.install(plans, evaluation.settings()).stream()
                    .collect(Collectors.toMap(WorkflowInstallation.Installed::code, item -> item));
            check(installed.size() == plans.size(), "流程发布结果与核准计划不符");
            var items = new ArrayList<SolutionStepVO>();
            for (var step : review.plan().view().items()) {
                if (!FLOW.equals(step.kind())) {
                    items.add(step);
                    continue;
                }
                var result = installed.remove(step.key());
                check(result != null && result.version() == step.version() && result.digest().matches("[a-f0-9]{64}"), "流程 " + step.key() + " 实际发布结果与核准计划不符");
                baseline.add(new Baseline(FLOW, result.code(), result.version(), result.digest()));
                items.add(new SolutionStepVO(FLOW, step.key(), step.name(), step.action(), step.sourceVersion(), step.previousVersion(), step.version(), result.details(), null));
            }
            check(installed.isEmpty(), "流程发布结果包含未核准的流程");
            return List.copyOf(items);
        }
    }

    private SolutionRunVO lockRequest(Command command) {
        ledger.limitLockWait();
        ledger.lock("request/" + command.requestId());
        return ledger.existing(command.requestId(), command.planId(), command.bundle().digest());
    }

    /** 提交结果不明时先按原请求查账，避免覆盖已成功的记录。 */
    public SolutionRunVO failure(Command command, PublicationAttempt<SolutionStepVO> attempt, String message) {
        var existing = lockRequest(command);
        if (existing != null) {
            return existing;
        }
        String detail = attempt.failed() + "。" + message;
        String reason = detail.length() > 700 ? detail.substring(0, 700) : detail;
        return ledger.append(command.bundle(), command.requestId(), command.planId(), "FAILED", reason, attempt.steps());
    }
}
