package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper.Dependencies;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowDelivery.Candidate;
import sm.system.workflow.WorkflowDelivery.Option;
import sm.system.workflow.WorkflowInstallation.Baseline;
import sm.system.workflow.WorkflowReview.Source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static sm.system.workflow.WorkflowBusiness.FieldType.TEXT;

class WorkflowDeliveryServiceTests {
    private static final String BILL = "demo.office.travel";
    private static final String CODE = "差旅/审批";
    private static final String NAME = "出差审批";
    private static final String MODEL = """
            {"schemaVersion":2,"approvalViewKey":"approval:publishedBill","businessRevision":"7",
             "variables":[{"key":"expenseId","name":"报销ID","type":"TEXT"},{"key":"reviewers","type":"TEXT","defaultValue":"9152,9153"}],
             "nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                      {"x":0,"y":100,"id":"review","type":"approval","name":"审核","userIds":["9152"],"roleIds":["8152"],
                        "displayNames":{"9152":"来源姓名","8152":"来源角色"},"participantVariable":"reviewers"},
                      {"x":0,"y":200,"id":"push","type":"service","name":"生成报销","service":"demo.office.travel:createExpense",
                        "serviceRevision":"4","serviceInputs":{"travelId":{"variable":"billId"}},"serviceOutput":"expenseId"},
                      {"x":0,"y":300,"id":"end","type":"end","name":"结束"}],
             "edges":[{"id":"first","source":"start","target":"review"},{"id":"next","source":"review","target":"push"},
                      {"id":"last","source":"push","target":"end"}]}
            """;
    private final DesignMapper designs = mock(DesignMapper.class);
    private final ReleaseMapper releases = mock(ReleaseMapper.class);
    private final BindingMapper bindings = mock(BindingMapper.class);
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final RoleReferenceReader roles = mock(RoleReferenceReader.class);
    private final WorkflowDeliveryService delivery = new WorkflowDeliveryService(new DeliveryCompiler(new DeliveryBaseline(designs, releases), new BusinessDirectory(List.of(), List.of()), mock(FeaturePathReader.class)), releases, bindings, users, roles);
    private final ReleaseEntity release = new ReleaseEntity();

    @BeforeAll
    static void initMetadata() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "delivery");
        TableInfoHelper.initTableInfo(assistant, DesignEntity.class);
        TableInfoHelper.initTableInfo(assistant, ReleaseEntity.class);
    }

    @BeforeEach
    void setup() {
        release.setId(91L);
        release.setBusinessType(BILL);
        release.setCode(CODE);
        release.setName(NAME);
        release.setPublishedVersion(3);
        release.setAutomationAuthorized(false);
        release.setModel(MODEL);
        when(releases.selectOne(any())).thenReturn(release);
        when(releases.catalog(Set.of(BILL))).thenReturn(List.of(new Dependencies(null, NAME, CODE, 3, BILL, "[\"demo.office.travel:createExpense\"]")));
        when(users.findByIds(Set.of(9152L, 9153L))).thenReturn(Map.of(
                9152L, new UserReference(9152L, "A-01", "来源姓名", "account", "mail", true),
                9153L, new UserReference(9153L, "A-02", "审核人", "login", "mail", true)));
        when(roles.numbersByIds(Set.of(8152L))).thenReturn(Map.of(8152L, "FINANCE"));
        when(users.findEnabledNumbers(Set.of("A-01", "A-02"))).thenReturn(Set.of("A-01", "A-02"));
        when(roles.findNumbers(Set.of("FINANCE"))).thenReturn(Set.of("FINANCE"));
    }

    private static Candidate candidate(String billVersion, String ruleVersion) {
        var business = mock(WorkflowBusiness.class);
        when(business.key()).thenReturn(BILL);
        when(business.revision()).thenReturn(billVersion);
        when(business.conditionFields()).thenReturn(Map.of("billId", TEXT, "department", TEXT, "reason", TEXT));
        when(business.detailFields()).thenReturn(Map.of("fees", Map.of("project", TEXT)));
        when(business.services()).thenReturn(List.of(new BusinessService("createExpense", "生成报销", List.of(new Parameter("travelId", "出差申请ID", TEXT, true)),
                new Parameter("expenseId", "报销ID", TEXT, true), true, true, ruleVersion)));
        return new Candidate(business, 7, Map.of("createExpense", 4), Set.of("department", "fees.project"));
    }

    private String export() {
        return delivery.export(CODE, 3, candidate("7", "4"));
    }

    private DeliveryBaseline.Current original() {
        var design = new DesignEntity();
        design.setId(63L);
        design.setBusinessType(BILL);
        design.setPublishedVersion(3);
        design.setCode(CODE);
        design.setName(NAME);
        design.setModel(MODEL.replace("\"approvalViewKey\":\"approval:publishedBill\",\"businessRevision\":\"7\",", "")
                .replace("\"serviceRevision\":\"4\",", ""));
        design.setVersion(6);
        release.setDefinitionId(design.getId());
        return new DeliveryBaseline.Current(design, release);
    }

    @Test
    void copyingRecompilesNamesAndInputsWithoutAnActiveBindingOrExecutionGrant() {
        String code = "复制差旅审批";
        var source = new Option(CODE, NAME, 3, BILL, List.of("createExpense"));
        var baseline = mock(DeliveryBaseline.class);
        when(baseline.current(CODE)).thenReturn(original());
        when(baseline.current(code)).thenReturn(new DeliveryBaseline.Current(null, null));
        var target = candidate("1", "1").business();
        when(target.key()).thenReturn("demo.other.request");
        when(target.featureKey()).thenReturn("demo/other/request");
        when(target.approvalViewKey()).thenReturn("approval:publishedBill");
        when(target.services()).thenReturn(List.of(new BusinessService("toExpense", "生成报销", List.of(new Parameter("sourceRequestId", "申请ID", TEXT, true)),
                new Parameter("expenseId", "报销ID", TEXT, true), true, true, "1")));
        var candidate = new Candidate(target, 7, Map.of("toExpense", 1), Set.of());
        var features = mock(FeaturePathReader.class);
        when(features.lockVisibleFeature(target.featureKey())).thenReturn(true);
        var businesses = new BusinessDirectory(List.of(target), List.of());
        var operator = mock(CurrentUserContext.class);
        when(operator.getUserId()).thenReturn(8L);
        var writer = new DesignWriter(designs, releases, bindings, operator, businesses, null, new FlowPrivilegeService(businesses, features), features);
        var development = new WorkflowDevelopmentService(baseline, new DeliveryCompiler(baseline, businesses, features), writer);
        var saved = new AtomicReference<DesignEntity>();
        when(designs.insert(any(DesignEntity.class))).thenAnswer(invocation -> {
            var design = invocation.getArgument(0, DesignEntity.class);
            design.setId(123L);
            saved.set(design);
            return 1;
        });
        when(designs.selectById(123L)).thenAnswer(invocation -> saved.get());
        when(designs.updateById(any(DesignEntity.class))).thenReturn(1);
        when(releases.insert(any(ReleaseEntity.class))).thenReturn(1);
        try (var permissions = mockStatic(StpUtil.class); var transaction = mockStatic(TransactionSynchronizationManager.class)) {
            assertThatThrownBy(() -> development.prepare(source, code, candidate, Map.of()))
                    .isInstanceOf(BizException.class).hasMessageContaining("缺少转换规则映射");
            var plan = development.prepare(source, code, candidate, Map.of("createExpense", "toExpense"));
            assertThat(plan.model()).contains("demo.other.request:toExpense", "sourceRequestId", "expenseId", "9152", "8152")
                    .doesNotContain("travelId", "serviceRevision", "businessRevision");
            assertThat(plan.publication()).contains("\"serviceRevision\":\"1\"", "\"businessRevision\":\"1\"");
            assertThatThrownBy(() -> development.publish(plan)).isInstanceOf(IllegalStateException.class).hasMessageContaining("写事务");
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            transaction.when(TransactionSynchronizationManager::isCurrentTransactionReadOnly).thenReturn(true);
            assertThatThrownBy(() -> development.publish(plan)).isInstanceOf(IllegalStateException.class).hasMessageContaining("写事务");
            verifyNoInteractions(designs);
            transaction.when(TransactionSynchronizationManager::isCurrentTransactionReadOnly).thenReturn(false);
            assertThat(development.publish(plan)).isEqualTo("123");
            var published = ArgumentCaptor.forClass(ReleaseEntity.class);
            verify(releases).insert(published.capture());
            assertThat(published.getValue().getAutomationAuthorized()).isFalse();
            assertThat(published.getValue().getAuthorizationUserId()).isNull();
            assertThat(published.getValue().getBusinessType()).isEqualTo(target.key());
            assertThat(published.getValue().getPublishedVersion()).isOne();
            assertThat(release.getModel()).isEqualTo(MODEL);
            verifyNoInteractions(bindings);
            verify(target, never()).prepareServiceSubmission(anyLong(), any());
        }
    }

    @Test
    void reusingTheReleaseStillChecksTheEffectiveBusinessRevisionWithoutGrantingExecution() {
        var source = new Option(CODE, NAME, 3, BILL, List.of("createExpense"));
        var baseline = mock(DeliveryBaseline.class);
        when(baseline.current(CODE)).thenReturn(original());
        var target = candidate("7", "4");
        when(target.business().approvalViewKey()).thenReturn("approval:publishedBill");
        var features = mock(FeaturePathReader.class);
        var businesses = new BusinessDirectory(List.of(target.business()), List.of());
        var writer = new DesignWriter(designs, releases, bindings, mock(CurrentUserContext.class), businesses, null,
                new FlowPrivilegeService(businesses, features), features);
        var development = new WorkflowDevelopmentService(baseline, new DeliveryCompiler(baseline, businesses, features), writer);
        try (var permissions = mockStatic(StpUtil.class); var transaction = mockStatic(TransactionSynchronizationManager.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            var plan = development.prepare(source, CODE, target, Map.of("createExpense", "createExpense"));
            assertThat(plan.version()).isEqualTo(plan.previousVersion());
            assertThat(development.publish(plan)).isEqualTo("63");
            when(target.business().revision()).thenReturn("8");
            assertThatThrownBy(() -> development.publish(plan)).isInstanceOf(BizException.class).hasMessageContaining("依赖已变化");
            verify(releases, never()).insert(any(ReleaseEntity.class));
            assertThat(release.getAutomationAuthorized()).isFalse();
            verifyNoInteractions(bindings);
        }
    }

    @Test
    void publishingRejectsAChangedLocalDraftEvenWhenThePublishedVersionIsUnchanged() {
        var source = new Option(CODE, NAME, 3, BILL, List.of("createExpense"));
        var baseline = mock(DeliveryBaseline.class);
        var initial = original();
        when(baseline.current(CODE)).thenReturn(initial);
        var target = new Candidate(candidate("8", "5").business(), 7, Map.of("createExpense", 5), Set.of());
        var compiler = new DeliveryCompiler(baseline, new BusinessDirectory(List.of(), List.of()), mock(FeaturePathReader.class));
        var writer = mock(DesignWriter.class);
        var development = new WorkflowDevelopmentService(baseline, compiler, writer);
        try (var permissions = mockStatic(StpUtil.class); var transaction = mockStatic(TransactionSynchronizationManager.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            var plan = development.prepare(source, CODE, target, Map.of("createExpense", "createExpense"));
            assertThat(plan.version()).isEqualTo(4);
            assertThat(plan.details()).anyMatch(item -> item.contains("原冻结规则") && item.contains("重新绑定"));
            initial.design().setName("本地调整");
            initial.design().setVersion(7);
            assertThatThrownBy(() -> development.publish(plan)).isInstanceOf(BizException.class).hasMessageContaining("重新预检");
            assertThatThrownBy(() -> development.prepare(source, CODE, target, Map.of("createExpense", "createExpense")))
                    .isInstanceOf(BizException.class).hasMessageContaining("本地未发布修改");
            verifyNoInteractions(writer);
        }
    }

    @Test
    void selectsFrozenGraphAndChecksTheTargetWithoutGrantingOrUsingTheSourceAuthorization() {
        assertThat(delivery.catalog(Set.of(BILL))).containsExactly(new Option(CODE, NAME, 3, BILL, List.of("createExpense")));
        String content = export();
        assertThat(content).contains("A-01", "A-02", "FINANCE", "participantNumbers", "userNumbers", "roleNumbers")
                .doesNotContain("9152", "9153", "8152", "userIds", "roleIds", "displayNames", "来源姓名", "mail", "account", "automationAuthorized",
                        "approvalViewKey", "serviceRevision", "businessRevision");
        var target = candidate("2", "1");
        var result = delivery.preview(new Source(CODE, NAME, 3, content, null), Map.of(BILL, target), false);
        assertThat(result.issues()).isEmpty();
        assertThat(result.details()).anyMatch(item -> item.contains("来源规则版本 4") && item.contains("目标候选版本 1"))
                .anyMatch(item -> item.contains("审核授权")).anyMatch(item -> item.contains("人员变量 A-02"));
        verify(target.business(), never()).prepareServiceSubmission(anyLong(), any());
        verifyNoInteractions(bindings);
        assertThat(release.getModel()).isEqualTo(MODEL);
        assertThat(release.getAutomationAuthorized()).isFalse();
    }

    @Test
    void sameReleaseChecksInstalledDefinitionWithoutResolvingSourceNumbersAgain() {
        var existing = new DesignEntity();
        existing.setBusinessType(BILL);
        existing.setPublishedVersion(3);
        existing.setModel(MODEL);
        when(designs.selectOne(any())).thenReturn(existing);
        var baseline = new Baseline(3, new DeliveryBaseline.Current(existing, release).digest());
        var source = new Source(CODE, NAME, 3, export(), baseline);
        var target = Map.of(BILL, candidate("7", "4"));
        when(users.findEnabledNumbers(any())).thenReturn(Set.of());
        when(roles.findNumbers(any())).thenReturn(Set.of());
        var installed = delivery.preview(source, target, true);
        assertThat(installed.issues()).isEmpty();
        assertThat(installed.details()).anyMatch(item -> item.contains("沿用目标流程 V3")).noneMatch(item -> item.contains("待确认") || item.contains("重新审核"));
        verify(users, never()).findEnabledNumbers(any());
        verify(roles, never()).findNumbers(any());
        assertThat(delivery.preview(source, target, false).issues()).anyMatch(item -> item.contains("FINANCE"));
        existing.setModel(MODEL.replace("生成报销", "现场草稿"));
        assertThat(delivery.preview(source, target, true).issues()).anyMatch(item -> item.contains("草稿"));
    }

    @Test
    void reportsMissingParticipantsAndConflictingLocalDesignTogether() {
        var existing = new DesignEntity();
        existing.setBusinessType("other");
        existing.setPublishedVersion(8);
        when(designs.selectOne(any())).thenReturn(existing);
        when(users.findEnabledNumbers(any())).thenReturn(Set.of("A-01"));
        when(roles.findNumbers(any())).thenReturn(Set.of());
        var result = delivery.preview(new Source(CODE, NAME, 3, export(), null), Map.of(BILL, candidate("2", "1")), false);
        assertThat(result.previousVersion()).isEqualTo(8);
        assertThat(result.issues()).anyMatch(item -> item.contains("变量 reviewers") && item.contains("A-02"))
                .anyMatch(item -> item.contains("节点 审核") && item.contains("FINANCE"))
                .anyMatch(item -> item.contains("关联其他单据"));
    }

    @Test
    void rejectsRepinningAChangedRuleAndTamperingWithTheContractOrParticipant() {
        var content = export();
        var target = Map.of(BILL, candidate("1", "1"));
        assertThatThrownBy(() -> delivery.preview(new Source(CODE, NAME, 2, content, null), target, false)).isInstanceOf(BizException.class).hasMessageContaining("清单");
        assertThat(delivery.preview(new Source(CODE, NAME, 3, content.replace("\"writes\":true", "\"writes\":false"), null), target, false).issues())
                .anyMatch(item -> item.contains("服务依赖"));
        assertThatThrownBy(() -> delivery.preview(new Source(CODE, NAME, 3, content.replace("\"userNumbers\":[\"A-01\"]", "\"userIds\":[\"123\"]"), null), target, false))
                .isInstanceOf(BizException.class).hasMessageContaining("userIds");
        release.setModel(MODEL.replace("\"serviceRevision\":\"4\"", "\"serviceRevision\":\"3\""));
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("转换规则");
        release.setModel(MODEL.replace("\"businessRevision\":\"7\"", "\"businessRevision\":\"6\""));
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("来源单据版本");
    }

    @Test
    void missingRoleDoesNotHideServiceDriftOrEnableOrdinaryPublication() {
        release.setModel(MODEL.replace("\"userIds\":[\"9152\"],", "").replace(",\"participantVariable\":\"reviewers\"", "")
                .replace(",{\"key\":\"reviewers\",\"type\":\"TEXT\",\"defaultValue\":\"9152,9153\"}", ""));
        String content = export().replace("\"writes\":true", "\"writes\":false");
        when(roles.findNumbers(any())).thenReturn(Set.of());
        var target = candidate("1", "1");
        assertThat(delivery.preview(new Source(CODE, NAME, 3, content, null), Map.of(BILL, target), false).issues())
                .anyMatch(item -> item.contains("FINANCE")).anyMatch(item -> item.contains("服务依赖"));
        var graph = FlowRules.read(content).path("model");
        assertThatThrownBy(() -> new FlowGraph(target.business(), graph.toString())).isInstanceOf(BizException.class).hasMessageContaining("请设置审批人");
    }

    @Test
    void rejectsUnportableReferencesIncludingNestedDetailConditionsAndScriptsButPreservesPlainText() {
        var graph = FlowGraph.readModel(MODEL);
        var edge = (ObjectNode) graph.path("edges").get(0);
        edge.putObject("condition").put("field", "reason").put("operator", "EQ").put("value", "123456789");
        release.setModel(graph.toString());
        assertThat(export()).contains("123456789");
        edge.putObject("condition").put("collection", "fees").put("aggregate", "ANY").putObject("filter")
                .put("logic", "AND").putArray("rules").addObject().put("field", "project").put("operator", "EQ").put("value", "123456789");
        release.setModel(graph.toString());
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("fees.project");
        release.setModel(MODEL.replace("\"variable\":\"billId\"", "\"value\":\"123456789\""));
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("固定单据");
        release.setModel(MODEL.replace("\"variable\":\"billId\"", "\"variable\":\"idVar\"")
                .replace("\"variables\":[", "\"variables\":[{\"key\":\"idVar\",\"type\":\"TEXT\",\"defaultValue\":\"123456789\"},"));
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("固定单据");
        release.setModel(MODEL.replace("\"type\":\"service\"", "\"type\":\"script\",\"script\":\"return true\""));
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("脚本");
    }

    @Test
    void conversionRequiresAnUnmodifiedBillIdUntilTheServiceExecutes() {
        var graph = FlowGraph.readModel(MODEL);
        graph.withArray("variables").addObject().put("key", "sourceId").put("type", "TEXT").put("source", "billId");
        ((ObjectNode) graph.at("/nodes/2/serviceInputs/travelId")).put("variable", "sourceId");
        graph.withArray("nodes").addObject().put("id", "entry").put("name", "人工录入").put("type", "manual")
                .put("x", 0).put("y", 250).put("output", "sourceId").putArray("userIds").add("9152");
        var edges = graph.withArray("edges");
        var next = (ObjectNode) edges.get(1);
        var last = (ObjectNode) edges.get(2);
        var afterEntry = edges.addObject().put("id", "afterEntry").put("source", "entry").put("target", "end");
        last.put("target", "entry");
        release.setModel(graph.toString());
        assertThat(export()).contains("sourceId");

        next.put("target", "entry");
        afterEntry.put("target", "push");
        last.put("target", "end");
        release.setModel(graph.toString());
        assertThatThrownBy(this::export).isInstanceOf(BizException.class).hasMessageContaining("sourceId").hasMessageContaining("改写");
    }

    @Test
    void reverseLookupIncludesActiveExternalRoutesAffectedByATargetChange() {
        var binding = new Dependencies(910L, "总部出差", CODE, 3, BILL, "[\"demo.office.travel:createExpense\"]");
        when(bindings.activeDependencies(Set.of("demo.office.expense"), true)).thenReturn(List.of(binding));
        when(bindings.activeDependencies(Set.of("demo.office.other"), true)).thenReturn(List.of(binding));
        assertThat(delivery.impacts(Set.of("demo.office.expense"), Set.of("createExpense"))).singleElement().asString()
                .contains("总部出差", CODE, "createExpense");
        assertThat(delivery.impacts(Set.of("demo.office.other"), Set.of("other"))).isEmpty();
    }
}
