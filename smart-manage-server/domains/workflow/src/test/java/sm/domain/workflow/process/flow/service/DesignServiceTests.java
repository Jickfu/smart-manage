package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.converter.FlowConverterImpl;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.form.SimulationForm;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.FieldType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DesignServiceTests {
    private final CurrentUserContext current = mock(CurrentUserContext.class);
    private final WorkflowBusiness provider = mock(WorkflowBusiness.class);
    private final BindingMapper bindings = mock(BindingMapper.class);
    private final DesignMapper designs = mock(DesignMapper.class);
    private final FeaturePathReader features = mock(FeaturePathReader.class);

    private DesignService service() {
        when(provider.key()).thenReturn("sample");
        when(provider.featureKey()).thenReturn("demo/office/apply");
        when(provider.conditionFields()).thenReturn(Map.of("days", FieldType.NUMBER));
        var secured = new AspectJProxyFactory(new FlowPrivilegeService());
        secured.addAspect(new AdministratorOnlyAspect(current));
        return new DesignService(designs, null, bindings, current, new BusinessDirectory(List.of(provider)), new FlowConverterImpl(), null, null, null, null, features, null, secured.getProxy());
    }

    @Test
    void hiddenBusinessIsOnlyReturnedForExistingDefinition() {
        var definition = new DesignEntity();
        definition.setBusinessType("sample");
        definition.setModel(FlowRulesTests.MODEL);
        when(designs.selectById(20L)).thenReturn(definition);
        var path = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3, false);
        when(features.findBoundPath(path.featureKey())).thenReturn(java.util.Optional.of(path));
        var service = service();
        assertTrue(service.businesses().isEmpty());
        var bound = service.detail(20L).getBoundBusiness();
        assertTrue(bound.isDirectoryHidden());
        assertEquals(FieldType.NUMBER, bound.getConditionFields().get("days"));
        definition.setBusinessType("removed");
        assertEquals(null, service.detail(20L).getBoundBusiness());
    }

    @Test
    void simulationChecksTheRealAdministratorBeforeCompilingAScriptDraft() {
        var design = service();
        doThrow(new IllegalStateException("非管理员")).when(current).checkAdministrator();
        var form = new SimulationForm();
        form.setBusinessType("sample");
        form.setModel(FlowRulesTests.MODEL);
        form.setVariables(Map.of("days", "4"));
        assertEquals(List.of("first", "other", "last"), design.simulate(form).getEdgeIds());
        form.setModel(FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"script\",\"script\":\"return true\""));
        assertThrows(IllegalStateException.class, () -> design.simulate(form));
    }

    @Test
    void modelValuesRetainExactDigitsOnBothEditorReadPathsAndDuringRouting() {
        service();
        for (String literal : List.of("9007199254740993", "12.34567890123456789", "0.0000001", "100.0")) {
            var model = FlowRulesTests.MODEL.replace("\"value\":\"3\"", "\"value\":" + literal);
            for (String output : List.of(FlowGraph.versionedModel(model), FlowGraph.withoutScriptSource(model))) {
                var threshold = FlowRules.read(output).at("/edges/1/condition/rules/0/value");
                assertTrue(threshold.isTextual());
                assertEquals(0, FlowRules.number(literal).compareTo(FlowRules.number(threshold.asText())));
                assertEquals(List.of("first", "short"), new FlowGraph(provider, output).simulate(Map.of("days", literal)).getEdgeIds());
            }
        }
    }

    @Test
    void blankBindingConditionIsNotReturnedAsJsonToTheEditor() {
        var binding = new BindingEntity();
        binding.setCondition("  \n\t");
        when(bindings.selectById(8L)).thenReturn(binding);
        when(current.isAdministrator()).thenReturn(true);
        assertEquals(null, service().binding(8L).getCondition());
    }

    @Test
    void existingBindingDetailPreservesAggregateAndRowFilterThresholds() {
        var binding = new BindingEntity();
        binding.setCondition("""
                {"collection":"lines","aggregate":"SUM","field":"amount","operator":"EQ","value":9007199254740993,
                "filter":{"field":"amount","operator":"GE","value":0.0000001}}
                """);
        when(bindings.selectById(8L)).thenReturn(binding);
        when(current.isAdministrator()).thenReturn(true);
        var condition = FlowRules.read(service().binding(8L).getCondition());
        assertTrue(condition.path("value").isTextual());
        assertEquals("9007199254740993", condition.path("value").textValue());
        assertEquals("0.0000001", condition.at("/filter/value").textValue());
        var fields = Map.of("lines", Map.of("amount", FieldType.NUMBER));
        FlowRules.validate(condition, Map.of(), fields, 0);
        assertTrue(FlowRules.matches(condition, Map.of(), fields, Map.of("lines", List.of(Map.of("amount", "9007199254740993")))));
    }
}
