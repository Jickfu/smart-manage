package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowBusiness.ServiceContext;
import sm.system.workflow.WorkflowBusinessCatalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static sm.system.workflow.WorkflowBusiness.FieldType.NUMBER;
import static sm.system.workflow.WorkflowBusiness.FieldType.TEXT;

class ServiceBindingTests {
    private static final String MODEL = """
            {"schemaVersion":2,"variables":[{"key":"input","type":"TEXT","source":"startDate"},{"key":"days","type":"NUMBER"},{"key":"result","type":"TEXT"}],
             "nodes":[{"x":0,"y":0,"id":"start","type":"start","name":"开始"},
                      {"x":0,"y":100,"id":"calc","type":"service","name":"计算","service":"travel:calculate",
                       "serviceInputs":{"date":{"variable":"input"},"rate":{"value":"12.345678901234567890"}},"serviceOutput":"days"},
                      {"x":0,"y":200,"id":"review","type":"approval","name":"审核","userIds":["13"]},
                      {"x":0,"y":300,"id":"end","type":"end","name":"结束"}],
             "edges":[{"id":"first","source":"start","target":"calc"},{"id":"next","source":"calc","target":"review"},
                      {"id":"last","source":"review","target":"end"}]}
            """;
    private final WorkflowBusiness leave = mock(WorkflowBusiness.class);
    private final WorkflowBusiness travel = mock(WorkflowBusiness.class);
    private final ServiceContext context = new ServiceContext("leave", 5L, 6L, 7L, 8L);
    private final BusinessService calculation = new BusinessService("calculate", "计算", List.of(new Parameter("date", "日期", TEXT, true),
            new Parameter("rate", "费率", NUMBER, true)), new Parameter("days", "天数", NUMBER, true));

    @BeforeEach
    void setup() {
        when(leave.key()).thenReturn("leave");
        when(leave.conditionFields()).thenReturn(Map.of("startDate", TEXT));
        when(travel.key()).thenReturn("travel");
        when(travel.services()).thenReturn(List.of(calculation));
    }

    private FlowGraph compile(String model) {
        return new FlowGraph(leave, model, List.of(leave, travel));
    }

    private FlowGraph writeGraph(BusinessService first, BusinessService second, boolean alternatives) {
        when(leave.services()).thenReturn(List.of(first, second));
        String routes = alternatives ? """
                {"id":"early","source":"review","target":"first","priority":1,"condition":{"field":"startDate","operator":"EMPTY"}},
                {"id":"other","source":"review","target":"second","isDefault":true},
                {"id":"finish","source":"first","target":"end"}
                """ : """
                {"id":"after","source":"review","target":"first"},
                {"id":"then","source":"first","target":"second"}
                """;
        return compile("""
                {"schemaVersion":2,"nodes":[
                  {"id":"start","type":"start","name":"开始","x":0,"y":0},
                  {"id":"review","type":"approval","name":"审批","x":0,"y":100,"userIds":["13"]},
                  {"id":"first","type":"service","name":"首项","service":"leave:%s","x":0,"y":200},
                  {"id":"second","type":"service","name":"次项","service":"leave:%s","x":0,"y":300},
                  {"id":"end","type":"end","name":"结束","x":0,"y":400}],
                 "edges":[{"id":"begin","source":"start","target":"review"},%s,{"id":"last","source":"second","target":"end"}]}
                """.formatted(first.code(), second.code(), routes));
    }

    @Test
    void writePathRequiresAllWritesOnOneCompleteRoute() {
        var first = new BusinessService("first", "生成订单", List.of(), null, true, true, "1");
        var second = new BusinessService("second", "生成明细", List.of(), null, true, true, "2");
        var alternative = writeGraph(first, second, true);
        assertTrue(alternative.hasWritePath(first::equals));
        assertTrue(alternative.hasWritePath(second::equals));
        assertFalse(alternative.hasWritePath(service -> false));

        var serial = writeGraph(first, second, false);
        assertFalse(serial.hasWritePath(first::equals));
        assertFalse(serial.hasWritePath(second::equals));
        assertTrue(serial.hasWritePath(service -> true));
    }

    @Test
    void onlyVersionedWritesCountAtTheMergeOfTwoRoutes() {
        var read = new BusinessService("read", "查询", List.of(), null, true, false, "1");
        var unversioned = new BusinessService("legacy", "登记", List.of(), null, true, true);
        var write = new BusinessService("create", "生成订单", List.of(), null, true, true, "2");
        assertFalse(writeGraph(read, unversioned, false).hasWritePath(service -> true));
        assertTrue(writeGraph(unversioned, write, false).hasWritePath(write::equals));
        // 优先分支只查询，先到达同一结束节点。缺省分支仍需独立核对下推结果。
        var alternative = writeGraph(read, write, true);
        assertEquals(List.of(write), alternative.versionedWrites().stream().map(FlowGraph.WriteNode::service).toList());
        assertTrue(alternative.hasWritePath(write::equals));
        assertFalse(alternative.hasWritePath(read::equals));
    }

    @Test
    void runtimeCatalogAppearsWithoutRestartAndCannotShadowAnInstalledBusiness() {
        var catalog = mock(WorkflowBusinessCatalog.class);
        var directory = new BusinessDirectory(List.of(leave), List.of(catalog));
        assertThrows(BizException.class, () -> directory.require("travel"));
        when(catalog.find("travel")).thenReturn(Optional.of(travel));
        when(catalog.businesses()).thenReturn(List.of(travel));
        assertEquals(travel, directory.require("travel"));
        assertEquals(2, directory.providers().size());
        when(catalog.find("leave")).thenReturn(Optional.of(leave));
        when(catalog.businesses()).thenReturn(List.of(leave));
        assertThrows(IllegalStateException.class, () -> directory.require("leave"));
        assertThrows(IllegalStateException.class, directory::providers);
    }

    @Test
    void numberQueriesSkipOnlyCatalogsWhoseNumbersAreImmutable() {
        var fixed = mock(WorkflowBusinessCatalog.class);
        when(fixed.supportsNumberChanges()).thenReturn(false);
        when(fixed.find("travel")).thenReturn(Optional.of(travel));
        var other = mock(WorkflowBusiness.class);
        when(other.key()).thenReturn("other");
        var mutable = mock(WorkflowBusinessCatalog.class);
        when(mutable.supportsNumberChanges()).thenReturn(true);
        when(mutable.find("other")).thenReturn(Optional.of(other));
        when(mutable.businesses()).thenReturn(List.of(other));
        var directory = new BusinessDirectory(List.of(leave), List.of(fixed, mutable));

        assertEquals(Optional.empty(), directory.numberProvider("travel"));
        assertEquals(Optional.of(leave), directory.numberProvider("leave"));
        assertEquals(Optional.of(other), directory.numberProvider("other"));
        assertEquals(Set.of(leave, other), Set.copyOf(directory.numberProviders()));
        verify(fixed, never()).businesses();
        verify(fixed, never()).find(any());
        assertEquals(travel, directory.require("travel"));
    }

    @Test
    void approvalViewIsProvidedOnlyByTheBusinessAndNotSharedWithEditableModels() {
        when(leave.approvalViewKey()).thenReturn("approval:publishedBill");
        String snapshot = compile(MODEL).publication();
        assertEquals("approval:publishedBill", FlowGraph.readModel(snapshot).path("approvalViewKey").asText());
        assertThrows(BizException.class, () -> FlowGraph.draftModel(snapshot));
        assertThrows(BizException.class, () -> compile(snapshot));
        assertEquals(FlowGraph.versionedModel(MODEL), FlowGraph.versionedModel(snapshot));
        assertEquals(FlowGraph.withoutScriptSource(MODEL), FlowGraph.withoutScriptSource(snapshot));
    }

    @Test
    void releaseUsesOriginalSchemaAndIgnoresColumnsAddedAfterPublication() {
        when(leave.revision()).thenReturn("1");
        when(leave.detailFields()).thenReturn(Map.of("costs", Map.of("amount", NUMBER)));
        String snapshot = compile(MODEL).publication();
        assertEquals("1", FlowGraph.readModel(snapshot).path("businessRevision").asText());
        assertThrows(BizException.class, () -> FlowGraph.draftModel(snapshot));
        assertThrows(BizException.class, () -> compile(snapshot));
        assertThrows(BizException.class, () -> FlowGraph.released(leave, MODEL, owner -> travel));

        var current = mock(WorkflowBusiness.class);
        when(current.key()).thenReturn("leave");
        when(current.revision()).thenReturn("2");
        when(current.conditionFields()).thenReturn(Map.of("startDate", TEXT, "days", NUMBER));
        when(current.detailFields()).thenReturn(Map.of("costs", Map.of("amount", NUMBER, "name", TEXT)));
        assertThrows(BizException.class, () -> FlowGraph.released(current, snapshot, owner -> travel));
        when(current.releasedBusiness("1")).thenReturn(leave);
        var graph = FlowGraph.released(current, snapshot, owner -> travel);
        var input = Map.of("startDate", "2026-08-20", "days", 99, "costs", List.of(Map.of("amount", 10, "name", "费用")));
        assertEquals(Map.of("startDate", "2026-08-20", "input", "2026-08-20", "costs", List.of(Map.of("amount", BigDecimal.TEN))),
                graph.initialSubmission(current, 23L, input));
        assertThrows(BizException.class, () -> graph.initialSubmission(current, 23L, Map.of("unknown", "value")));
        when(current.conditionFields()).thenReturn(Map.of("startDate", NUMBER));
        assertThrows(BizException.class, () -> graph.initialSubmission(current, 23L, input));
    }

    @Test
    void serviceReadsFrozenHeadFieldAndNeverFallsBackToLatestRule() {
        var original = new BusinessService("calculate", "计算", calculation.inputs(), calculation.output(), false, false, "1");
        when(travel.services()).thenReturn(List.of(original));
        String draft = MODEL.replace("\"variable\":\"input\"", "\"variable\":\"startDate\"");
        String snapshot = compile(draft).publication();
        assertEquals("1", FlowGraph.readModel(snapshot).path("nodes").get(1).path("serviceRevision").asText());
        assertThrows(BizException.class, () -> FlowGraph.draftModel(snapshot));
        assertThrows(BizException.class, () -> compile(snapshot));
        assertThrows(BizException.class, () -> FlowGraph.released(leave, draft, owner -> travel));
        when(travel.services()).thenReturn(List.of(calculation));
        assertThrows(BizException.class, () -> FlowGraph.released(leave, snapshot, owner -> travel));
        when(travel.releasedService("calculate", "1")).thenReturn(calculation, original);
        assertThrows(BizException.class, () -> FlowGraph.released(leave, snapshot, owner -> travel));

        var graph = FlowGraph.released(leave, snapshot, owner -> travel);
        var arguments = Map.<String, Object>of("date", "2026-01-01", "rate", new BigDecimal("12.345678901234567890"));
        when(travel.executeBoundService(context, original, arguments)).thenReturn(BigDecimal.TEN);
        assertEquals(BigDecimal.TEN, graph.service("calc").execute(context, Map.of("startDate", "2026-01-01")));
        verify(travel, never()).executeService(any(), any(), any());
    }

    @Test
    void publicationRechecksExternalServiceVisibilityBeforeGrantingExecution() {
        when(travel.featureKey()).thenReturn("demo/office/travel");
        var features = mock(FeaturePathReader.class);
        var privilege = new FlowPrivilegeService(new BusinessDirectory(List.of(leave, travel), List.of()), features);
        var release = new ReleaseEntity();
        when(features.lockVisibleFeature(travel.featureKey())).thenReturn(false, true);
        assertThrows(BizException.class, () -> privilege.approvePublication(leave, MODEL, release, 1L));
        assertEquals(null, release.getAutomationAuthorized());
        privilege.approvePublication(leave, MODEL, release, 1L);
        assertEquals(true, release.getAutomationAuthorized());
    }

    @Test
    void firstEditionServiceBindingsAreUpgradedWithoutRewritingUserContent() {
        String original = MODEL.replace("\"schemaVersion\":2", "\"schemaVersion\":1")
                .replace("\"service", "\"action").replace("\"calc\"", "\"action\"");
        var upgraded = FlowGraph.readModel(original);
        assertEquals(FlowRules.read(MODEL.replace("\"calc\"", "\"action\"")), upgraded);
        assertEquals(upgraded, FlowGraph.readModel(original.replace("\"schemaVersion\":1,", "")));
        assertEquals("days", compile(original).service("action").output());

        String script = """
                {"schemaVersion":1,"nodes":[{"type":"script","action":"travel:calculate","script":"return variables.action;",
                 "actionInputs":{"action":{"variable":"action"}},"actionOutput":"action"}],"edges":[]}
                """;
        var node = FlowGraph.readModel(script).path("nodes").get(0);
        assertEquals("travel:calculate", node.path("service").textValue());
        assertEquals("return variables.action;", node.path("script").textValue());
        assertEquals("action", node.path("serviceInputs").path("action").path("variable").textValue());
        assertEquals("action", node.path("serviceOutput").textValue());
    }

    @Test
    void mixedServiceFormatsCannotOverwriteBindings() {
        String mixed = MODEL.replace("\"serviceOutput\":", "\"actionOutput\":\"result\",\"serviceOutput\":");
        assertThrows(BizException.class, () -> FlowGraph.versionedModel(mixed));
        assertThrows(BizException.class, () -> FlowGraph.versionedModel(mixed.replace("\"schemaVersion\":2", "\"schemaVersion\":1")));
    }

    @Test
    void optionalBindingsMayBeEmptyButUnknownKeysAreRejected() {
        var optional = new Parameter("description", "备注", TEXT, false);
        when(travel.services()).thenReturn(List.of(new BusinessService("calculate", "计算", List.of(calculation.inputs().getFirst(), calculation.inputs().getLast(), optional), calculation.output())));
        for (String empty : List.of("\"description\":{\"variable\":\"\"},", "\"description\":{\"value\":\"\"},", "")) {
            compile(MODEL.replace("\"rate\":", empty + "\"rate\":"));
        }
        assertThrows(BizException.class, () -> compile(MODEL.replace("\"rate\":", "\"unknown\":{\"value\":\"\"},\"rate\":")));
    }

    @Test
    void qualifiedPublicServiceBindsOnlyDeclaredArgumentsAndKeepsPrecision() {
        var graph = compile(MODEL);
        assertEquals(List.of("first", "next", "last"), graph.simulate(Map.of()).getEdgeIds());
        verify(travel, never()).executeService(any(), any(), any());
        var operation = graph.service("calc");
        var arguments = Map.<String, Object>of("date", "2026-01-01", "rate", new BigDecimal("12.345678901234567890"));
        when(travel.executeService(context, "calculate", arguments)).thenReturn(BigDecimal.TEN);
        assertEquals(BigDecimal.TEN, operation.execute(context, graph.initial(Map.of("startDate", "2026-01-01"))));
        assertThrows(BizException.class, () -> operation.execute(context, Map.of()));
        when(travel.executeService(context, "calculate", arguments)).thenReturn("错误类型");
        assertThrows(BizException.class, () -> operation.execute(context, Map.of("input", "2026-01-01")));
        verify(leave, never()).executeService(any(), any(), any());
    }

    @Test
    void neitherPrivateNorUndeclaredServicesCanBeForcedThroughTheModel() {
        assertThrows(BizException.class, () -> new FlowGraph(leave, MODEL));
        assertThrows(BizException.class, () -> compile(MODEL.replace("travel:calculate", "calculate")));
        when(travel.services()).thenReturn(List.of(new BusinessService("calculate", "私有", calculation.inputs(), calculation.output(), true, false)));
        assertThrows(BizException.class, () -> compile(MODEL));
        assertThrows(BizException.class, () -> FlowGraph.released(leave, MODEL, owner -> travel));
    }

    @Test
    void rejectsInvalidOrForgedBindingsBeforeExecution() {
        for (String model : List.of(
                MODEL.replace("\"variable\":\"input\"", "\"variable\":\"unknownField\""),
                MODEL.replace("\"variable\":\"input\"", "\"variable\":\"days\""),
                MODEL.replace("\"variable\":\"input\"", "\"variable\":\"input\",\"value\":\"manual\""),
                MODEL.replace("\"rate\":", "\"triggerId\":"),
                MODEL.replace("12.345678901234567890", "abc"),
                MODEL.replace("\"serviceOutput\":\"days\"", "\"serviceOutput\":\"input\""),
                MODEL.replace(",\"serviceOutput\":\"days\"", ""),
                MODEL.replace("\"rate\":", "\"extra\":{\"value\":\"1\"},\"rate\":"))) {
            assertThrows(BizException.class, () -> compile(model));
        }
        verify(travel, never()).executeService(any(), any(), any());
    }

    @Test
    void cannotUseBusinessDataAsApprovalAuthorityAndWritesRequirePriorApproval() {
        when(travel.services()).thenReturn(List.of(new BusinessService("calculate", "写入", calculation.inputs(), calculation.output(), false, true)));
        assertThrows(BizException.class, () -> compile(MODEL));
        when(travel.services()).thenReturn(List.of(new BusinessService("calculate", "人员", calculation.inputs(), new Parameter("name", "名称", TEXT, true))));
        var returnsText = MODEL.replace("\"serviceOutput\":\"days\"", "\"serviceOutput\":\"result\"");
        compile(returnsText);
        assertThrows(BizException.class, () -> compile(returnsText.replace("\"serviceOutput\":\"result\"", "\"serviceOutput\":\"startDate\"")));
        assertThrows(BizException.class, () -> compile(returnsText.replace("\"userIds\":[\"13\"]", "\"participantVariable\":\"result\"")));
    }
}
