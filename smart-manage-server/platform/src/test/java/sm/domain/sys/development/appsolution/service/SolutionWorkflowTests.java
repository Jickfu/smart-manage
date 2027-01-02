package sm.domain.sys.development.appsolution.service;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO;
import sm.domain.sys.development.appsolution.service.SolutionChecks.Selection;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowDelivery;
import sm.system.workflow.WorkflowInstallation;
import sm.system.workflow.WorkflowReview;
import sm.system.workflow.WorkflowReview.Mapping;
import sm.system.workflow.WorkflowReview.Route;
import sm.system.workflow.WorkflowReview.Settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SolutionWorkflowTests {
    private static final String KEY = "demo.office.travel";
    private static final String DEFINITION = """
            {"objectKey":"demo.office.travel","name":"出差申请","workflowEnabled":true}
            """;
    private static final BillDelivery.Snapshot SOURCE = new BillDelivery.Snapshot(KEY, "出差申请", 8, DEFINITION, Map.of(), true, 2);
    private static final SolutionArchive.Flow FLOW = new SolutionArchive.Flow("approval", "出差审批", 2, "{}");
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final BillDelivery bills = mock(BillDelivery.class);
    private final ConversionDelivery rules = mock(ConversionDelivery.class);
    private final SolutionLedger ledger = mock(SolutionLedger.class);
    private final SolutionWorkflows workflows = new SolutionWorkflows(beans.getBeanProvider(WorkflowDelivery.class), beans.getBeanProvider(WorkflowReview.class), bills, rules);
    private final JsonMapper json = JsonMapper.builder().build();
    private final SolutionArchive archive = new SolutionArchive(json);
    private final DirectoryInstallation directories = mock(DirectoryInstallation.class);
    private final SolutionPlanner planner = new SolutionPlanner(bills, rules, ledger, workflows, json, mock(CurrentUserContext.class), directories, mock(ReportDelivery.class), mock(PrintDelivery.class));

    private AppSolutionEntity solution() {
        var entity = new AppSolutionEntity();
        entity.setNumber("travel");
        entity.setName("差旅管理");
        entity.setApplication("demo.office");
        entity.setLineage("572a534b-263a-4c55-beac-160dc7bb3701");
        return entity;
    }

    private byte[] zip() {
        return archive.create(solution(), "1.0.0", "", List.of(SOURCE), List.of(), List.of(FLOW));
    }

    @Test
    void requiresBothTheSelectedVersionAndAllItsRuleDependencies() {
        var workflow = mock(WorkflowDelivery.class);
        beans.registerSingleton("delivery", workflow);
        var dependencies = new WorkflowDelivery.Option("approval", "出差审批", 2, KEY, List.of("createExpense"));
        when(workflow.catalog(Set.of(KEY))).thenReturn(List.of(dependencies));
        var selected = new Selection(List.of(KEY), List.of(), List.of(new SolutionFlowForm("approval", 2)));
        assertThat(assertThrows(BizException.class, () -> workflows.selected(selected)).getMsg()).contains("createExpense");
        var missing = new Selection(List.of(KEY), List.of(), List.of(new SolutionFlowForm("approval", 1)));
        assertThat(assertThrows(BizException.class, () -> workflows.selected(missing)).getMsg()).contains("V1");
        var ordinary = new Selection(List.of(KEY), List.of(), List.of());
        assertThat(assertThrows(BizException.class, () -> workflows.export(ordinary, List.of(SOURCE), List.of())).getMsg()).contains(KEY);
    }

    @Test
    void refusesForgedInstallationBeforeStartingATransaction() {
        var tx = mock(SolutionInstallTxService.class);
        var service = new SolutionInstallService(archive, null, null, tx);
        var form = new SolutionInstallForm(Base64.getEncoder().encodeToString(zip()), "0".repeat(64), "a751fdb5-dd50-45a8-a93d-2e292b0e37ae");
        assertThat(assertThrows(BizException.class, () -> service.install(form)).getMsg()).contains("仅支持预检");
        verifyNoInteractions(tx, ledger);
    }

    @Test
    void cannotReplaceTheArchiveOrExpandAnUnspecifiedScopeWhenSavingMappings() {
        var reviewer = new SolutionReviewer(archive, planner, json);
        var service = new SolutionCandidateService(null, null, new SolutionCandidateTxService(null, reviewer, null, json), reviewer);
        String content = Base64.getEncoder().encodeToString(zip());
        var settings = new Settings(List.of(), List.of(), List.of(), List.of());
        assertThat(assertThrows(BizException.class, () -> service.saveCandidate(new SolutionReviewForm(1L, 1, content, settings))).getMsg()).contains("已有候选");
        var user = new Mapping("USER", "BIZ_REVIEWER", 1L);
        var duplicate = new Settings(List.of(user, new Mapping("USER", "BIZ_REVIEWER", 2L)), List.of(), List.of(), List.of());
        assertThat(assertThrows(BizException.class, () -> service.previewCandidate(new SolutionReviewForm(null, null, content, duplicate))).getMsg()).contains("重复");
        var broadened = new Route("approval", "差旅", "ALL", 1L, false, 40, null, null, null);
        var ambiguous = new Settings(List.of(), List.of(broadened), List.of(), List.of());
        assertThat(assertThrows(BizException.class, () -> service.previewCandidate(new SolutionReviewForm(null, null, content, ambiguous))).getMsg()).contains("组织范围");
        var foreign = new Settings(List.of(), List.of(), List.of(), List.of("another"));
        assertThat(assertThrows(BizException.class, () -> service.previewCandidate(new SolutionReviewForm(null, null, content, foreign))).getMsg()).contains("本包");
        verifyNoInteractions(bills, rules, ledger);
    }

    @Test
    void explicitMappingUsesTargetAssessmentWithoutRequiringTheSourceNumberToExist() {
        var review = mock(WorkflowReview.class);
        beans.registerSingleton("review", review);
        var provider = mock(WorkflowDelivery.class);
        beans.registerSingleton("delivery", provider);
        firstInstallation();
        var business = mock(WorkflowBusiness.class);
        when(bills.approval(DEFINITION, 1, List.of())).thenReturn(new BillDelivery.Approval(business, Set.of()));
        var candidate = new WorkflowDelivery.Candidate(business, 8, Map.of(), Set.of());
        var source = new WorkflowReview.Source("approval", "出差审批", 2, "{}", null);
        var settings = new Settings(List.of(new Mapping("ROLE", "BIZ_AUDITOR", 7001L)), List.of(), List.of(), List.of());
        var flow = new WorkflowReview.Flow("approval", KEY, false, "{}", List.of(), Map.of(), Map.of(), List.of("现场审核岗"), Map.of(), Map.of(), Map.of());
        var assessed = new WorkflowReview.Assessment(List.of(flow), List.of(), List.of(), Map.of(), Map.of(), List.of(), List.of(), List.of(), List.of(), "revision", List.of(new WorkflowInstallation.Plan("approval", "出差审批", KEY, "{}", 0, 1, "{}")));
        when(review.assess(List.of(source), Map.of(KEY, candidate), settings, Set.of(), Set.of())).thenReturn(assessed);
        var result = planner.review(archive.parse(zip()), settings);
        assertThat(result.assessment()).isEqualTo(assessed);
        assertThat(result.plan().view().items().getLast().changes()).containsExactly("现场审核岗");
        assertThat(result.plan().view().issues()).isEmpty();
        assertThat(result.plan().view().planId()).isEmpty();
        verifyNoInteractions(provider);
    }

    @Test
    void acceptsExistingRoleNumbersAndFullSizeWorkflowConditions() {
        var role = new Mapping("ROLE", "岗".repeat(254) + "𠮷", 2L);
        var person = new Mapping("USER", "员".repeat(100), 3L);
        var rule = "{\"field\":\"reason\",\"operator\":\"EQ\",\"value\":\"" + "行".repeat(640) + "\"}";
        var condition = "{\"logic\":\"OR\",\"rules\":[" + String.join(",", java.util.Collections.nCopies(100, rule)) + "]}";
        var route = new Route("approval", "总部", "ORG", 1L, true, 100, condition, 1L, 0);
        var selections = new Settings(List.of(role, person), List.of(route), List.of(), List.of());
        SolutionReviewChecks.request(new SolutionReviewForm(1L, 1, null, selections));
        var invalid = new Settings(List.of(new Mapping("ROLE", role.number() + "末", 2L)), List.of(), List.of(), List.of());
        assertThrows(BizException.class, () -> SolutionReviewChecks.request(new SolutionReviewForm(1L, 1, null, invalid)));
    }

    private void firstInstallation() {
        var descriptor = new BillDescriptor(KEY, "出差申请", 1, "METADATA", List.of(), List.of(), List.of(BillDescriptor.Operation.WORKFLOW));
        var design = new BillDelivery.Plan(descriptor, DEFINITION, null, 0, List.of(), List.of(), List.of(), Map.of(), List.of(), false);
        when(bills.plan(KEY, DEFINITION.strip(), Map.of(), null, List.of())).thenReturn(design);
    }

    private SolutionPackage localNumberPackage(boolean approval, boolean includeDirectory) {
        var model = (ObjectNode) json.readTree(DEFINITION);
        model.put("workflowEnabled", approval);
        model.putObject("numbering").put("source", "LOCAL");
        var source = new BillDelivery.Snapshot(KEY, "出差申请", 8, model.toString(), Map.of(), approval, 4);
        var application = new SolutionDirectory.Application("office", "办公", "app", "#165dff", 1, null);
        var menu = new SolutionDirectory.Menu("travel", "出差申请", null, KEY, "demo:office:travel:listPage", null, null, 1, true);
        var directory = includeDirectory ? new SolutionDirectory(application, List.of(menu)) : null;
        var operations = approval ? List.of(BillDescriptor.Operation.WORKFLOW) : List.<BillDescriptor.Operation>of();
        var descriptor = new BillDescriptor(KEY, "出差申请", 1, "METADATA", List.of(), List.of(), operations);
        var pending = new BillDelivery.Plan(descriptor, source.definition(), null, 0, List.of(), List.of(), List.of(), Map.of(), List.of(), true);
        if (approval) {
            when(bills.plan(KEY, source.definition(), Map.of(), "demo.office", List.of())).thenReturn(pending);
        } else {
            when(bills.plan(KEY, source.definition(), Map.of(), null, List.of())).thenReturn(pending);
        }
        return archive.parse(archive.create(solution(), "1.1.0", "", List.of(source), List.of(), approval ? List.of(FLOW) : List.of(), directory));
    }

    private DirectoryInstallation.Plan directoryPlan(SolutionPackage bundle, Long appId, boolean enabled) {
        var manifest = bundle.manifest();
        var target = new DirectoryCatalog.Target(1, appId, 0, enabled, manifest.lineage(), manifest.directory().application());
        var view = new SolutionDirectoryPlanVO(appId == null, appId == null && manifest.hasFlows(), "digest", List.of());
        return new DirectoryInstallation.Plan(target, manifest.directory(), Map.of(), view);
    }

    @Test
    void initialApprovalActivationCannotWaitForNumberSetupAfterInstallation() {
        var bundle = localNumberPackage(true, true);
        when(directories.plan(eq(bundle.manifest()), eq(false), anyList())).thenReturn(directoryPlan(bundle, null, false));
        var workflow = mock(WorkflowDelivery.class);
        beans.registerSingleton("delivery", workflow);
        var business = mock(WorkflowBusiness.class);
        when(bills.approval(bundle.definition(bundle.manifest().ofKind("BILL").getFirst()).toString(), 1, List.of()))
                .thenReturn(new BillDelivery.Approval(business, Set.of()));
        var candidate = new WorkflowDelivery.Candidate(business, 8, Map.of(), Set.of());
        when(workflow.preview(new WorkflowReview.Source("approval", "出差审批", 2, "{}", null), Map.of(KEY, candidate), false))
                .thenReturn(new WorkflowDelivery.Preview(KEY, 0, List.of(), List.of()));
        var view = planner.plan(bundle).view();
        assertThat(view.issues()).singleElement().asString().contains(KEY, "本地编号规则尚未绑定");
        assertThat(view.planId()).isEmpty();
    }

    @Test
    void firstResourcePackageRequiresAnOnlineApplicationAndReadyNumbering() {
        var bundle = localNumberPackage(false, false);
        var catalog = mock(DirectoryCatalog.class);
        var installation = new DirectoryInstallation(catalog, mock(DirectoryLedger.class), json);
        var resourcePlanner = new SolutionPlanner(bills, rules, ledger, workflows, json, mock(CurrentUserContext.class), installation, mock(ReportDelivery.class), mock(PrintDelivery.class));
        when(catalog.target(bundle.manifest().application(), false)).thenReturn(
                new DirectoryCatalog.Target(1, 42L, 0, true, null, null),
                new DirectoryCatalog.Target(1, 42L, 1, false, null, null));
        var live = resourcePlanner.plan(bundle).view();
        assertThat(live.issues()).singleElement().asString().contains(KEY, "本地编号规则尚未绑定", "无目录方案");
        assertThat(live.planId()).isEmpty();
        var offline = resourcePlanner.plan(bundle).view();
        assertThat(offline.issues()).singleElement().asString().contains("目标应用不存在或未启用");
        assertThat(offline.planId()).isEmpty();
    }

    @Test
    void newLocalNumberingDuringUpgradeRequiresTheApplicationToBeOffline() {
        var bundle = localNumberPackage(false, true);
        var manifest = bundle.manifest();
        when(ledger.installed(manifest.number())).thenReturn(new SolutionLedger.Installed(manifest.lineage(), manifest.application(), "1.0.0", "previous", 0, Map.of()));
        when(directories.plan(eq(manifest), eq(false), anyList()))
                .thenReturn(directoryPlan(bundle, 42L, true), directoryPlan(bundle, 42L, false));
        var live = planner.plan(bundle).view();
        assertThat(live.issues()).singleElement().asString().contains(KEY, "本地编号规则尚未绑定");
        assertThat(live.planId()).isEmpty();
        var offline = planner.plan(bundle).view();
        assertThat(offline.issues()).isEmpty();
        assertThat(offline.planId()).isNotBlank();
    }

    @Test
    void reportsMissingOptionalDomainAndNeverIssuesAnInstallationToken() {
        firstInstallation();
        // 审批业务目录属于平台。即使单据可完整编译，也不能代替可选领域提供流程审核或安装。
        when(bills.approval(DEFINITION, 1, List.of())).thenReturn(new BillDelivery.Approval(mock(WorkflowBusiness.class), Set.of()));
        var result = planner.plan(archive.parse(zip())).view();
        assertThat(result.readOnly()).isTrue();
        assertThat(result.planId()).isEmpty();
        assertThat(result.issues()).anyMatch(reason -> reason.contains("未安装工作流"));
    }

    @Test
    void brokenLocalDraftReportsTheCauseWithoutMisdiagnosingMappingsOrRoutes() {
        when(bills.plan(KEY, DEFINITION.strip(), Map.of(), null, List.of())).thenThrow(new BizException(ResultEnum.PARAM_ERROR, "单据有本地未发布修改"));
        var bundle = archive.parse(zip());
        var settings = new Settings(List.of(), List.of(), List.of(), List.of());
        assertThat(planner.plan(bundle).view().issues()).singleElement().asString().contains("单据有本地未发布修改");
        var evaluation = new SolutionReviewer(archive, planner, json).evaluate(bundle, settings);
        assertThat(evaluation.review().plan().view().issues()).singleElement().asString().contains("单据有本地未发布修改");
        assertThat(evaluation.review().assessment().flows()).isEmpty();
    }

    @Test
    void targetCandidateUsesLocalVersionWhileCheckingTheOriginalPublication() {
        var workflow = mock(WorkflowDelivery.class);
        beans.registerSingleton("delivery", workflow);
        var bundle = archive.parse(zip());
        var business = mock(WorkflowBusiness.class);
        firstInstallation();
        when(bills.approval(DEFINITION, 1, List.of())).thenReturn(new BillDelivery.Approval(business, Set.of("department")));
        var candidate = new WorkflowDelivery.Candidate(business, 8, Map.of(), Set.of("department"));
        when(workflow.preview(new WorkflowReview.Source("approval", "出差审批", 2, "{}", null), Map.of(KEY, candidate), false))
                .thenReturn(new WorkflowDelivery.Preview(KEY, 0, List.of("服务依赖"), List.of()));
        var result = planner.plan(bundle).view();
        assertThat(result.readOnly()).isTrue();
        assertThat(result.planId()).isEmpty();
        assertThat(result.issues()).isEmpty();
        assertThat(result.items().getLast().action()).isEqualTo("REVIEW");
    }

    @Test
    void recheckingTheInstalledArchiveShowsTheLocalVersionWithoutRequestingAMapping() {
        var workflow = mock(WorkflowDelivery.class);
        beans.registerSingleton("delivery", workflow);
        var bundle = archive.parse(zip());
        var manifest = bundle.manifest();
        var descriptor = new BillDescriptor(KEY, "出差申请", 1, "METADATA", List.of(), List.of(), List.of(BillDescriptor.Operation.WORKFLOW));
        var design = new BillDelivery.Plan(descriptor, DEFINITION, DEFINITION, 1, List.of(), List.of(), List.of(), Map.of(), List.of(), false);
        when(bills.plan(KEY, DEFINITION.strip(), Map.of(), null, List.of())).thenReturn(design);
        when(ledger.installed(manifest.number())).thenReturn(new SolutionLedger.Installed(manifest.lineage(), manifest.application(), manifest.release(), bundle.digest(), 0, Map.of()));
        var bill = new SolutionLedger.Baseline("BILL", KEY, 1, SolutionArchive.hash(DEFINITION));
        var flow = new SolutionLedger.Baseline("FLOW", "approval", 1, "a".repeat(64));
        when(ledger.verifyOwnership(manifest)).thenReturn(Map.of(bill.identity(), bill, flow.identity(), flow));
        var business = mock(WorkflowBusiness.class);
        when(bills.approval(DEFINITION, 1, List.of())).thenReturn(new BillDelivery.Approval(business, Set.of()));
        var candidate = new WorkflowDelivery.Candidate(business, 8, Map.of(), Set.of());
        var source = new WorkflowReview.Source("approval", "出差审批", 2, "{}", new WorkflowInstallation.Baseline(1, flow.digest()));
        when(workflow.preview(source, Map.of(KEY, candidate), true)).thenReturn(new WorkflowDelivery.Preview(KEY, 1, List.of(), List.of()));
        var result = planner.plan(bundle).view();
        assertThat(result.issues()).isEmpty();
        assertThat(result.items().getLast().action()).isEqualTo("KEEP");
        assertThat(result.items().getLast().version()).isEqualTo(1);
        assertThat(result.planId()).isEmpty();
    }

    @Test
    void listsExternalRulesAndAffectedRoutesEvenWhenTheBillIsNotManaged() {
        var workflow = mock(WorkflowDelivery.class);
        beans.registerSingleton("delivery", workflow);
        var descriptor = new BillDescriptor(KEY, "出差申请", 2, "METADATA", List.of(), List.of(), List.of(BillDescriptor.Operation.WORKFLOW));
        var design = new BillDelivery.Plan(descriptor, DEFINITION, "{}", 1, List.of(), List.of(), List.of(), Map.of(), List.of("审批占用"), false);
        when(bills.plan(KEY, DEFINITION.strip(), Map.of(), null, List.of())).thenReturn(design);
        when(rules.affected(Set.of(KEY))).thenReturn(List.of("otherRule"));
        when(workflow.impacts(Set.of(KEY), Set.of("otherRule"))).thenReturn(List.of("外部差旅流程"));
        var business = mock(WorkflowBusiness.class);
        when(bills.approval(DEFINITION, 2, List.of())).thenReturn(new BillDelivery.Approval(business, Set.of()));
        var candidate = new WorkflowDelivery.Candidate(business, 8, Map.of(), Set.of());
        when(workflow.preview(new WorkflowReview.Source("approval", "出差审批", 2, "{}", null), Map.of(KEY, candidate), false)).thenReturn(new WorkflowDelivery.Preview(KEY, 0, List.of(), List.of()));
        var result = planner.plan(archive.parse(zip())).view();
        assertThat(result.issues()).anyMatch(issue -> issue.contains("不允许自动接管")).anyMatch(issue -> issue.contains("审批占用"))
                .anyMatch(issue -> issue.contains("包外") && issue.contains("otherRule"));
        assertThat(result.impacts()).containsExactly("外部差旅流程");
    }
}
