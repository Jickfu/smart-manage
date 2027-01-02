package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.role.contract.RoleReferenceReader.Role;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader.Seat;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowDelivery.Candidate;
import sm.system.workflow.WorkflowInstallation.Baseline;
import sm.system.workflow.WorkflowReview;
import sm.system.workflow.WorkflowReview.Assessment;
import sm.system.workflow.WorkflowReview.Mapping;
import sm.system.workflow.WorkflowReview.Route;
import sm.system.workflow.WorkflowReview.Sample;
import sm.system.workflow.WorkflowReview.Settings;
import sm.system.workflow.WorkflowReview.Source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static sm.system.workflow.WorkflowBusiness.FieldType.NUMBER;

class WorkflowReviewTests {
    private static final String BILL = "demo.office.travel";
    private static final String CODE = "travel";
    private static final String DEFINITION = """
        {"code":"travel","name":"出差","version":1,"business":"demo.office.travel","businessVersion":3,"services":{},
         "model":{"schemaVersion":2,"nodes":[{"id":"start","type":"start","name":"开始","x":0,"y":0},
          {"id":"approval","type":"approval","name":"差旅审批","x":0,"y":50,"userNumbers":["U1"],"roleNumbers":["ROLE1"],
           "participantVariable":"group","enterMessage":"提醒","enterMessageTemplate":true},
          {"id":"end","type":"end","name":"结束","x":0,"y":100}],
          "edges":[{"id":"first","source":"start","target":"approval"},{"id":"next","source":"approval","target":"end"}],
          "variables":[{"key":"group","type":"TEXT","participantNumbers":["U1"]}]}}
        """;
    private static final List<Source> SOURCES = List.of(new Source(CODE, "出差", 1, DEFINITION, null));
    private static final List<Mapping> MAPPINGS = List.of(new Mapping("USER", "U1", 9L), new Mapping("ROLE", "ROLE1", 10L));
    private static final Seat PRIMARY = new Seat(1L, 9L, 10L, false, 32L, 41L);
    private static final Seat SECONDARY = new Seat(2L, 9L, 10L, false, 33L, 42L);
    private final DesignMapper designs = mock(DesignMapper.class);
    private final BindingMapper bindings = mock(BindingMapper.class);
    private final ReleaseMapper releases = mock(ReleaseMapper.class);
    private final OrgReferenceReader orgs = mock(OrgReferenceReader.class);
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final RoleReferenceReader roles = mock(RoleReferenceReader.class);
    private final OrganizationMemberReader members = mock(OrganizationMemberReader.class);
    private final WorkflowBusiness business = mock(WorkflowBusiness.class);
    private final Map<String, Candidate> candidates = Map.of(BILL, new Candidate(business, 3, Map.of(), Set.of()));
    private final WorkflowReview service = new WorkflowReviewService(
            new DeliveryCompiler(new DeliveryBaseline(designs, releases), new BusinessDirectory(List.of(), List.of()), mock(FeaturePathReader.class)), bindings, releases, orgs, users, roles, members);

    @BeforeAll
    static void initMetadata() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "review");
        TableInfoHelper.initTableInfo(assistant, BindingEntity.class);
        TableInfoHelper.initTableInfo(assistant, DesignEntity.class);
        TableInfoHelper.initTableInfo(assistant, ReleaseEntity.class);
    }

    @BeforeEach
    void setup() {
        when(business.key()).thenReturn(BILL);
        when(business.revision()).thenReturn("2");
        when(business.conditionFields()).thenReturn(Map.of("estimatedAmount", NUMBER));
        when(business.detailFields()).thenReturn(Map.of("costs", Map.of("amount", NUMBER)));
        when(orgs.findAll()).thenReturn(List.of(
                new OrgReference(1L, null, "ROOT", "总部", "ROOT", "总部", "COMPANY", true, false),
                new OrgReference(2L, 1L, "CHILD", "一部", "ROOT/CHILD", "总部/一部", "DEPT", true, false)));
        when(orgs.requireScopeIds(1L, true)).thenReturn(List.of(1L, 2L));
        when(users.enabledIdsByNumbers(Set.of("U1"))).thenReturn(Map.of("U1", 90L));
        when(users.findByIds(any())).thenReturn(Map.of(
                90L, new UserReference(90L, "U1", "同码人", "username", "mail", true),
                9L, new UserReference(9L, "U2", "目标人", "login", "email", true)));
        when(roles.references(any(), any())).thenReturn(Map.of(10L, new Role(10L, "ROLE1", "财务")));
        seats(PRIMARY, SECONDARY);
    }

    private void seats(Seat... values) {
        when(members.resolveSeats(any(), any(), any(), anyBoolean())).thenReturn(List.of(values));
    }

    private static Route route(int priority, String operator) {
        String condition = operator == null ? null : "{\"field\":\"estimatedAmount\",\"operator\":\"" + operator + "\",\"value\":\"100\"}";
        return new Route(CODE, "总部" + priority, "ORG", 1L, false, priority, condition, null, null);
    }

    private Assessment assess(List<Route> routes, Sample... samples) {
        return service.assess(SOURCES, candidates, new Settings(MAPPINGS, routes, List.of(samples), List.of(CODE)), Set.of(), Set.of());
    }

    @Test
    void managedFlowUsesTargetSnapshotAndCannotSilentlyRestoreWithdrawnAuthorizationOrOverwriteDraft() {
        var settings = new Settings(MAPPINGS, List.of(route(100, null)), List.of(), List.of(CODE));
        var first = service.assess(SOURCES, candidates, settings, Set.of(), Set.of());
        var plan = first.plans().getFirst();
        assertThat(plan.previousVersion()).isZero();
        assertThat(plan.version()).isEqualTo(1);
        assertThat(plan.model()).contains("目标人").doesNotContain("businessRevision", "userNumbers");
        assertThat(FlowRules.read(plan.publication()).path("businessRevision").asText()).isEqualTo("2");
        var design = new DesignEntity();
        design.setId(100L);
        design.setBusinessType(BILL);
        design.setCode(CODE);
        design.setName(plan.name());
        design.setModel(plan.model());
        design.setPublishedVersion(1);
        design.setVersion(1);
        var release = new ReleaseEntity();
        release.setId(101L);
        release.setDefinitionId(design.getId());
        release.setBusinessType(BILL);
        release.setCode(CODE);
        release.setName(plan.name());
        release.setModel(plan.publication());
        release.setPublishedVersion(1);
        release.setAutomationAuthorized(true);
        release.setVersion(0);
        when(designs.selectOne(any())).thenReturn(design);
        when(releases.selectOne(any())).thenReturn(release);
        assertThat(service.assess(SOURCES, candidates, settings, Set.of(), Set.of()).issues()).anyMatch(reason -> reason.contains("不能接管"));
        var target = new DeliveryBaseline.Current(design, release);
        var baseline = new Baseline(1, target.digest());
        var managed = List.of(new Source(CODE, plan.name(), 1, DEFINITION, baseline));
        var local = new BindingEntity();
        local.setId(110L);
        local.setName("总部100");
        local.setBusinessType(BILL);
        local.setOrgId(1L);
        local.setOrgName("总部");
        local.setPriority(100);
        local.setEnabled(true);
        local.setIncludeChildren(false);
        local.setVersion(1);
        local.setPublishedVersion(1);
        local.setReleaseId(release.getId());
        when(bindings.selectList(any())).thenReturn(List.of(local));
        when(releases.selectByIds(Set.of(101L))).thenReturn(List.of(release));
        var selected = new Route(CODE, local.getName(), "ORG", 1L, false, 100, null, local.getId(), local.getVersion());
        settings = new Settings(MAPPINGS, List.of(selected), List.of(), List.of(CODE));
        var reuse = service.assess(managed, candidates, settings, Set.of(), Set.of());
        assertThat(reuse.plans().getFirst().version()).isEqualTo(1);
        assertThat(reuse.details()).anyMatch(line -> line.contains("保持启用") && line.contains("travel V1"));
        local.setEnabled(false);
        assertThat(service.assess(managed, candidates, settings, Set.of(), Set.of()).details())
                .anyMatch(line -> line.startsWith("启用 · 总部100") && line.contains("travel V1"));
        local.setEnabled(true);
        when(roles.references(any(), any())).thenReturn(Map.of(10L, new Role(10L, "ROLE1", "财务部")));
        var renamed = service.assess(managed, candidates, settings, Set.of(), Set.of());
        assertThat(renamed.evidence()).isNotEqualTo(reuse.evidence());
        assertThat(renamed.plans()).isEqualTo(reuse.plans());
        release.setAutomationAuthorized(false);
        release.setVersion(1);
        assertThat(target.digest()).isEqualTo(baseline.digest());
        when(business.fieldHints()).thenReturn(Map.of("bizDate", new WorkflowBusiness.FieldHint(WorkflowBusiness.InputKind.DATE, List.of())));
        var denied = service.assess(managed, candidates, settings, Set.of(), Set.of());
        assertThat(denied.evidence()).isNotEqualTo(renamed.evidence());
        assertThat(denied.issues()).anyMatch(reason -> reason.contains("授权已收回"));
        assertThat(denied.plans()).isEmpty();
        assertThat(denied.flows()).singleElement().satisfies(flow -> {
            assertThat(flow.previous()).hasSize(1);
            assertThat(flow.details()).anyMatch(detail -> detail.contains("授权已收回"));
            assertThat(flow.fieldHints()).containsKey("bizDate");
        });

        when(business.revision()).thenReturn("3");
        var upgrade = service.assess(managed, candidates, settings, Set.of(), Set.of());
        assertThat(upgrade.plans().getFirst().version()).isEqualTo(2);
        assertThat(upgrade.details()).anyMatch(line -> line.contains("停用并切换") && line.contains("travel V2"));
        assertThat(FlowRules.read(upgrade.plans().getFirst().publication()).path("businessRevision").asText()).isEqualTo("3");
        design.setModel(plan.model().replace("差旅审批", "本地审批"));
        var drift = service.assess(managed, candidates, settings, Set.of(), Set.of());
        assertThat(drift.plans()).isEmpty();
        assertThat(drift.issues()).anyMatch(reason -> reason.contains("草稿"));
        design.setModel(plan.model());
        design.setVersion(2);
        assertThat(target.digest()).isNotEqualTo(baseline.digest());
    }

    @Test
    void sameNumberIsOnlyASuggestionAndMissingScopeNeverMeansAll() {
        var ambiguous = new Route(CODE, "未确定", "ORG", null, false, 100, null, null, null);
        var result = service.assess(SOURCES, candidates, new Settings(List.of(), List.of(ambiguous), List.of(), List.of()), Set.of(), Set.of());
        assertThat(result.issues()).anyMatch(reason -> reason.contains("明确选择")).anyMatch(reason -> reason.contains("自动执行"))
                .anyMatch(reason -> reason.contains("尚未确认目标映射"));
        assertThat(result.references()).hasSize(2);
        assertThat(result.references().getFirst().suggestedId()).isEqualTo(90L);
        assertThat(result.references().getFirst().locations()).hasSize(2);
        assertThat(result.flows().getFirst().model()).doesNotContain("90", "同码人", "participantNumbers");
    }

    @Test
    void explicitMappingRebuildsIdsNamesAndParticipantVariableWithoutWritingOrDisclosingAccountData() {
        var sample = new Sample(BILL, 1L, Map.of("estimatedAmount", "100"), 9L);
        var result = assess(List.of(route(100, "GE")), sample);
        assertThat(result.issues()).isEmpty();
        assertThat(result.trials().getFirst().match()).contains("命中方案 总部100");
        assertThat(result.trials().getFirst().notes()).anyMatch(detail -> detail.contains("自审提示"));
        assertThat(result.seats()).anyMatch(detail -> detail.contains("有效参与人 1 人"));
        assertThat(result.details()).noneMatch(detail -> detail.contains("新增覆盖"));
        assertThat(result.flows().getFirst().model()).contains("\"userIds\":[\"9\"]", "\"roleIds\":[\"10\"]", "\"defaultValue\":\"9\"", "目标人", "财务")
                .doesNotContain("同码人", "email", "login", "userNumbers", "participantNumbers");
        assertThat(result.evidence()).isEqualTo(assess(List.of(route(100, "GE")), sample).evidence());
        seats(new Seat(1L, 9L, 10L, false, 52L, 41L), SECONDARY);
        assertThat(assess(List.of(route(100, "GE")), sample).evidence()).isNotEqualTo(result.evidence());
        verify(business, never()).prepareServiceSubmission(anyLong(), any());
    }

    @Test
    void samplesReuseTheResolvedApprovalScopeAndIgnoreOutOfScopeHigherPriorities() {
        var inherited = new Route(CODE, "总部及下级", "ORG", 1L, true, 100, null, null, null);
        var headquarters = new Route(CODE, "仅总部", "ORG", 1L, false, 200, null, null, null);
        var sample = new Sample(BILL, 2L, Map.of(), null);
        var result = assess(List.of(inherited, headquarters), sample, sample);
        assertThat(result.issues()).isEmpty();
        assertThat(result.trials()).hasSize(2).allSatisfy(trial -> assertThat(trial.match()).contains("命中方案 总部及下级"));
        verify(orgs).requireScopeIds(1L, true);
        verify(orgs, never()).requireAvailable(1L);
    }

    @Test
    void scopesCheckEachOrganizationAndRequireExplicitRoleMembers() {
        var descendants = new Route(CODE, "分部方案", "ORG", 1L, true, 1, null, null, null);
        var all = new Route(CODE, "全部方案", "ALL", null, false, 1, null, null, null);
        assertThat(assess(List.of(descendants)).issues()).isEmpty();
        seats(PRIMARY, new Seat(2L, 9L, null, true, 33L, null));
        assertThat(assess(List.of(all)).issues()).anyMatch(reason -> reason.contains("一部") && reason.contains("显式任职"));
        seats(PRIMARY);
        assertThat(assess(List.of(descendants)).issues()).anyMatch(reason -> reason.contains("一部") && reason.contains("未有效任职"));
        assertThat(assess(List.of(route(10, null))).issues()).isEmpty();
    }

    @Test
    void onlyConflictsThatCanReachTheHighestPriorityBlockApproval() {
        var base = route(100, null);
        var boundary = route(100, "GE");
        assertThat(assess(List.of(base, boundary)).issues()).anyMatch(reason -> reason.contains("相同最高优先级"));
        assertThat(assess(List.of(boundary, route(100, "LE"))).issues()).anyMatch(reason -> reason.contains("estimatedAmount=100"));
        var grouped = new Route(CODE, "分组", "ORG", 1L, false, 100, """
                {"logic":"AND","rules":[{"logic":"OR","rules":[{"field":"estimatedAmount","operator":"GE","value":"100.00000000000000001"}]}]}
                """, null, null);
        assertThat(assess(List.of(grouped, base)).issues()).anyMatch(reason -> reason.contains("100.00000000000000001"));
        assertThat(assess(List.of(boundary, route(100, "LT"))).issues()).isEmpty();
        assertThat(assess(List.of(base, base, route(101, null))).issues()).isEmpty();
    }

    @Test
    void detailConditionUsesRealMatcherAndUnmatchedExamplesAreReported() {
        var amount = new Route(CODE, "超额", "ORG", 1L, false, 2, """
                {"collection":"costs","aggregate":"SUM","field":"amount","operator":"GT","value":"100"}
                """, null, null);
        var boundary = new Sample(BILL, 1L, Map.of("costs", "[{\"amount\":45},{\"amount\":55}]"), null);
        var above = new Sample(BILL, 1L, Map.of("costs", "[{\"amount\":100.01}]"), null);
        var assessment = assess(List.of(amount, route(1, null)), boundary, above);
        assertThat(assessment.issues()).isEmpty();
        assertThat(assessment.trials().getFirst().match()).contains("样例 1", "命中方案 总部1");
        assertThat(assessment.trials().getLast().match()).contains("样例 2", "命中方案 超额");
        assertThat(assess(List.of(amount), boundary).issues()).anyMatch(reason -> reason.contains("没有匹配"));
    }

    @Test
    void bindingSwitchReplacesOnlyExactRevisionAndBindsAuthorizationWithoutReturningScriptBody() {
        var local = new BindingEntity();
        local.setId(22L);
        local.setName("原方案");
        local.setBusinessType(BILL);
        local.setOrgId(1L);
        local.setOrgName("总部");
        local.setPriority(100);
        local.setEnabled(true);
        local.setIncludeChildren(false);
        local.setVersion(2);
        local.setPublishedVersion(1);
        local.setReleaseId(88L);
        var release = new ReleaseEntity();
        release.setId(88L);
        release.setCode("local");
        release.setPublishedVersion(1);
        release.setVersion(1);
        release.setAutomationAuthorized(true);
        release.setModel("""
                {"schemaVersion":2,"nodes":[{"type":"script","script":"privateScript"}]}
                """);
        when(bindings.selectList(any())).thenReturn(List.of(local));
        when(releases.selectByIds(Set.of(88L))).thenReturn(List.of(release));
        var replacement = new Route(CODE, "新方案", "ORG", 1L, false, 100, null, 22L, 2);
        assertThat(assess(List.of(route(100, null))).issues()).anyMatch(reason -> reason.contains("冲突"));
        var switched = assess(List.of(replacement));
        assertThat(switched.issues()).isEmpty();
        assertThat(switched.flows().getFirst().previous()).singleElement().satisfies(previous -> {
            assertThat(previous.model()).doesNotContain("privateScript");
            assertThat(previous.bindings()).containsExactly("原方案");
        });
        release.setAutomationAuthorized(false);
        assertThat(assess(List.of(replacement)).evidence()).isNotEqualTo(switched.evidence());
        assertThat(assess(List.of(route(100, null))).issues()).anyMatch(reason -> reason.contains("授权已收回"));
        local.setVersion(3);
        assertThat(assess(List.of(replacement)).issues()).anyMatch(reason -> reason.contains("修订已变化"));
    }

    @Test
    void oneCandidateFlowKeepsEveryPreviousReleaseAndGroupsBindingsPointingAtTheSameRelease() {
        var first = new ReleaseEntity();
        first.setId(11L);
        first.setCode("A");
        first.setModel("{\"schemaVersion\":2,\"nodes\":[]}");
        first.setPublishedVersion(5);
        var second = new ReleaseEntity();
        second.setId(12L);
        second.setCode("B");
        second.setModel(first.getModel());
        second.setPublishedVersion(6);
        var routes = new java.util.ArrayList<Route>();
        var existing = new java.util.ArrayList<BindingEntity>();
        for (long index = 1; index <= 3; index++) {
            var previous = new BindingEntity();
            previous.setId(index);
            previous.setBusinessType(BILL);
            previous.setEnabled(true);
            previous.setName("原方案" + index);
            previous.setOrgId(1L);
            previous.setOrgName("总部");
            previous.setIncludeChildren(index == 1);
            previous.setPriority((int) index);
            previous.setVersion(1);
            previous.setReleaseId(index == 3 ? second.getId() : first.getId());
            previous.setPublishedVersion(index == 3 ? 6 : 5);
            existing.add(previous);
            routes.add(new Route(CODE, "切换" + index, "ORG", 1L, index == 2, (int) index, null, index, 1));
        }
        when(bindings.selectList(any())).thenReturn(existing);
        when(releases.selectByIds(Set.of(11L, 12L))).thenReturn(List.of(second, first));
        var result = assess(routes);
        assertThat(result.issues()).isEmpty();
        assertThat(result.details()).anyMatch(row -> row.contains("新增覆盖 总部/一部")).anyMatch(row -> row.contains("移除覆盖 总部/一部"));
        var previous = result.flows().getFirst().previous();
        assertThat(previous).hasSize(2);
        assertThat(previous.getFirst().bindings()).containsExactly("原方案1", "原方案2");
        assertThat(previous.getLast().bindings()).containsExactly("原方案3");
    }

    @Test
    void leaderVacancyAndAffectedExternalBindingsPreventApproval() {
        var leader = DEFINITION.replace("\"userNumbers\":[\"U1\"],\"roleNumbers\":[\"ROLE1\"],", "\"leaders\":true,")
                .replace("\"participantVariable\":\"group\",", "").replace("\"variables\":[{\"key\":\"group\",\"type\":\"TEXT\",\"participantNumbers\":[\"U1\"]}]", "\"variables\":[]");
        var settings = new Settings(List.of(), List.of(route(100, null)), List.of(), List.of(CODE));
        var changed = Set.of("demo.office.expense");
        when(bindings.activeDependencies(changed, true)).thenReturn(List.of(new ReleaseMapper.Dependencies(77L, "现场独立", "local", 1, BILL, "[\"demo.office.travel:createExpense\"]")));
        var result = service.assess(List.of(new Source(CODE, "出差", 1, leader, null)), candidates, settings, changed, Set.of("createExpense"));
        assertThat(result.issues()).anyMatch(reason -> reason.contains("现场独立")).anyMatch(reason -> reason.contains("没有合格办理人"));
        assertThat(result.seats()).anyMatch(detail -> detail.contains("空岗"));
    }
}
