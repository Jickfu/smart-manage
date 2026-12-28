package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowBusiness.ServiceContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void publicationRechecksExternalServiceVisibilityBeforeGrantingExecution() {
        when(travel.featureKey()).thenReturn("demo/office/travel");
        var features = mock(FeaturePathReader.class);
        var privilege = new FlowPrivilegeService(new BusinessDirectory(List.of(leave, travel)), features);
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
        assertThrows(BizException.class, () -> FlowGraph.released(leave, MODEL, List.of(travel)));
    }

    @Test
    void rejectsInvalidOrForgedBindingsBeforeExecution() {
        for (String model : List.of(
                MODEL.replace("\"variable\":\"input\"", "\"variable\":\"startDate\""),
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
        assertThrows(BizException.class, () -> compile(returnsText.replace("\"userIds\":[\"13\"]", "\"participantVariable\":\"result\"")));
    }
}
