package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.converter.FlowConverterImpl;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.form.SimulationForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.FieldType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DesignServiceTests {
    private final CurrentUserContext current = mock(CurrentUserContext.class);
    private final WorkflowBusiness provider = mock(WorkflowBusiness.class);
    private final BindingMapper bindings = mock(BindingMapper.class);
    private final DesignMapper designs = mock(DesignMapper.class);
    private final ReleaseMapper releases = mock(ReleaseMapper.class);
    private final FeaturePathReader features = mock(FeaturePathReader.class);

    @BeforeEach
    void registerReleaseColumns() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "binding-versions"), ReleaseEntity.class);
    }

    private FlowPrivilegeService privilege() {
        var secured = new AspectJProxyFactory(new FlowPrivilegeService());
        secured.addAspect(new AdministratorOnlyAspect(current));
        return secured.getProxy();
    }

    private DesignService service() {
        when(provider.key()).thenReturn("sample");
        when(provider.featureKey()).thenReturn("demo/office/apply");
        when(provider.conditionFields()).thenReturn(Map.of("days", FieldType.NUMBER));
        return new DesignService(designs, releases, bindings, current, new BusinessDirectory(List.of(provider)), new FlowConverterImpl(),
                null, null, null, null, features, mock(UserReferenceReader.class), privilege());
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
    void simulationChecksTheRealAdministratorBeforeCompilingAnyRestrictedDraft() {
        var design = service();
        doThrow(new IllegalStateException("非管理员")).when(current).checkAdministrator();
        var form = new SimulationForm();
        form.setBusinessType("sample");
        form.setModel(FlowRulesTests.MODEL);
        form.setVariables(Map.of("days", "4"));
        assertEquals(List.of("first", "other", "last"), design.simulate(form).getEdgeIds());
        for (String node : List.of("\"type\":\"script\",\"script\":\"return true\"", "\"type\":\"action\",\"action\":\"createExpense\"",
                "\"type\":\"message\",\"messageTemplate\":true")) {
            form.setModel(FlowRulesTests.MODEL.replace("\"type\":\"message\"", node));
            assertThrows(IllegalStateException.class, () -> design.simulate(form));
        }
        doNothing().when(current).checkAdministrator();
        assertEquals(List.of("first", "other", "last"), design.simulate(form).getEdgeIds());
    }

    @Test
    void disablingARestrictedBindingRequiresAdministratorEvenAfterRevocation() {
        var binding = binding(8L, 11L);
        binding.setVersion(2);
        binding.setEnabled(true);
        binding.setOrgId(3L);
        var release = release(11L, false);
        release.setModel(FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"message\",\"messageTemplate\":true"));
        when(bindings.selectById(8L)).thenReturn(binding);
        when(releases.selectById(11L)).thenReturn(release);
        when(current.getOrgId()).thenReturn(3L);
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR)).when(current).checkAdministrator();
        var commands = new DesignTxService(designs, releases, bindings, current, new BusinessDirectory(List.of()), null,
                privilege(), features, new FlowConverterImpl());
        var disable = new BindingEnableForm(8L, 2, false);
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, () -> commands.enable(disable)).getCode());
        verify(bindings, never()).updateById(binding);

        // 业务已卸载且执行授权已收回，管理员仍能停用方案。
        when(current.isAdministrator()).thenReturn(true);
        when(current.getUserId()).thenReturn(1L);
        doNothing().when(current).checkAdministrator();
        when(bindings.updateById(binding)).thenReturn(1);
        when(bindings.appendHistory(any(), eq(8L), eq(2), eq("DISABLE"), eq(1L))).thenReturn(1);
        commands.enable(disable);
        assertEquals(false, binding.getEnabled());
    }

    @Test
    void bindingListLoadsOnlyVersionFlagsOnceAndDistinguishesMissingVersions() {
        var page = new Page<BindingEntity>(1, 10, 4);
        page.setRecords(List.of(binding(1L, 11L), binding(2L, 12L), binding(3L, 13L), binding(4L, 11L)));
        when(current.isAdministrator()).thenReturn(true);
        when(bindings.selectPage(any(), any())).thenReturn(page);
        when(releases.selectList(any())).thenReturn(List.of(release(11L, null), release(12L, true), release(13L, false)));
        var design = service();
        var records = design.bindings(new FlowPageForm()).getRecords();
        assertEquals(null, records.get(0).getAutomationAuthorized());
        assertEquals(true, records.get(1).getAutomationAuthorized());
        assertEquals(false, records.get(2).getAutomationAuthorized());
        ArgumentCaptor<LambdaQueryWrapper<ReleaseEntity>> query = ArgumentCaptor.captor();
        verify(releases).selectList(query.capture());
        assertEquals("id,automation_authorized", query.getValue().getSqlSelect());
        when(releases.selectList(any())).thenReturn(List.of());
        assertEquals(ResultEnum.NOT_FOUND.getCode(), assertThrows(BizException.class, () -> design.bindings(new FlowPageForm())).getCode());
    }

    private BindingEntity binding(Long id, Long releaseId) {
        var binding = new BindingEntity();
        binding.setId(id);
        binding.setReleaseId(releaseId);
        return binding;
    }

    private ReleaseEntity release(Long id, Boolean authorized) {
        var release = new ReleaseEntity();
        release.setId(id);
        release.setAutomationAuthorized(authorized);
        return release;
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
        var binding = binding(8L, 11L);
        binding.setCondition("  \n\t");
        when(bindings.selectById(8L)).thenReturn(binding);
        when(releases.selectList(any())).thenReturn(List.of(release(11L, false)));
        when(current.isAdministrator()).thenReturn(true);
        var view = service().binding(8L);
        assertEquals(null, view.getCondition());
        assertEquals(false, view.getAutomationAuthorized());
    }

    @Test
    void existingBindingDetailPreservesAggregateAndRowFilterThresholds() {
        var binding = binding(8L, 11L);
        binding.setCondition("""
                {"collection":"lines","aggregate":"SUM","field":"amount","operator":"EQ","value":9007199254740993,
                "filter":{"field":"amount","operator":"GE","value":0.0000001}}
                """);
        when(bindings.selectById(8L)).thenReturn(binding);
        when(releases.selectList(any())).thenReturn(List.of(release(11L, null)));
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
