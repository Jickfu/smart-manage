package sm.domain.workflow.process.flow.service;

import java.util.AbstractList;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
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
import sm.domain.workflow.process.flow.model.vo.BusinessServiceVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowBusinessCatalog;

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
    private final ScriptRunner scripts = mock(ScriptRunner.class);

    @BeforeEach
    void registerReleaseColumns() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "binding-versions"), ReleaseEntity.class);
    }

    private FlowPrivilegeService privilege(BusinessDirectory directory) {
        var secured = new AspectJProxyFactory(new FlowPrivilegeService(directory, features));
        secured.addAspect(new AdministratorOnlyAspect(current));
        return secured.getProxy();
    }

    private DesignService service() {
        return service(List.of(provider));
    }

    private DesignService service(List<WorkflowBusiness> providers) {
        when(provider.key()).thenReturn("sample");
        when(provider.name()).thenReturn("出差申请");
        when(provider.featureKey()).thenReturn("demo/office/apply");
        when(provider.conditionFields()).thenReturn(Map.of("days", FieldType.NUMBER));
        var directory = new BusinessDirectory(providers, List.of());
        var secured = new AspectJProxyFactory(new DesignService(designs, releases, bindings, current, directory, new FlowConverterImpl(),
                null, null, null, scripts, features, mock(UserReferenceReader.class), privilege(directory)));
        secured.addAspect(new AdministratorOnlyAspect(current));
        return secured.getProxy();
    }

    @Test
    void serviceIdentityMustBeUnambiguousAtRegistration() {
        var providers = List.of(provider);
        when(provider.key()).thenReturn("sample:other");
        assertThrows(IllegalStateException.class, () -> new BusinessDirectory(providers, List.of()));
        when(provider.key()).thenReturn("sample");
        when(provider.services()).thenReturn(List.of(new BusinessService("other:days", "日期", List.of(), null)));
        assertThrows(IllegalStateException.class, () -> new BusinessDirectory(providers, List.of()));
        var days = new BusinessService("days", "日期", List.of(), null);
        when(provider.services()).thenReturn(List.of(days, days));
        assertThrows(IllegalStateException.class, () -> new BusinessDirectory(providers, List.of()));
    }

    @Test
    void serviceCandidatesFollowVisibleBusinessAndSupportNameAndCodeSearch() {
        var input = new Parameter("travelId", "出差申请ID", FieldType.TEXT, true);
        var output = new Parameter("expenseId", "报销单ID", FieldType.TEXT, true);
        when(provider.services()).thenReturn(List.of(new BusinessService("createExpense", "生成差旅报销草稿", List.of(input), output, true, true)));
        var design = service();
        var form = new FlowPageForm();
        form.setBusinessType("sample");
        assertEquals(0, design.servicePage(form).getTotal());
        var path = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3, true);
        when(features.findVisiblePaths(any())).thenReturn(List.of(path));
        form.setKeyword("报销");
        var service = design.servicePage(form).getRecords().getFirst();
        assertEquals("sample:createExpense", service.key());
        assertTrue(service.privateToDocument());
        assertTrue(service.writes());
        assertEquals(List.of(input), service.inputs());
        assertEquals(output, service.output());
        form.setKeyword("EXPENSE");
        assertEquals("生成差旅报销草稿", design.servicePage(form).getRecords().getFirst().name());
        form.setBusinessType("other");
        assertEquals(0, design.servicePage(form).getTotal());
        form.setBusinessType(null);
        assertEquals(0, design.servicePage(form).getTotal());
    }

    @Test
    void catalogPagesReadTheRequestedScopeOnceRegardlessOfCandidateCount() {
        var other = mock(WorkflowBusiness.class);
        when(other.key()).thenReturn("partner");
        when(other.featureKey()).thenReturn("demo/office/apply");
        var days = new BusinessService("daysBetween", "计算日期间隔", List.of(), null);
        when(other.services()).thenReturn(List.of(days));
        when(provider.services()).thenReturn(List.of(days));
        var design = service(List.of(other, provider));
        var path = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3, true);
        when(features.findVisiblePaths(Set.of(path.featureKey()))).thenReturn(List.of(path));
        // 统计列表读取次数，避免把机器性能或运行时长作为复杂度断言。
        var types = new AbstractList<String>() {
            private final List<String> keys = List.of("missing", "sample", "partner", "sample");
            private int reads;

            @Override
            public String get(int index) {
                reads++;
                return keys.get(index);
            }

            @Override
            public int size() {
                return keys.size();
            }
        };
        var form = new FlowPageForm();
        form.setBusinessType("sample");
        form.setBusinessTypes(types);
        assertEquals(2, design.businessPage(form).getTotal());
        assertEquals(types.size(), types.reads);
        assertEquals(2, design.servicePage(form).getTotal());
        assertEquals(2 * types.size(), types.reads);
    }

    @Test
    void serviceDirectorySharesPublicServicesWithoutExposingPrivateServicesToOtherDocuments() {
        var other = mock(WorkflowBusiness.class);
        when(other.key()).thenReturn("partner");
        when(other.name()).thenReturn("合同单据");
        when(other.featureKey()).thenReturn("sales/order/contract");
        var days = new BusinessService("daysBetween", "计算日期间隔", List.of(), new Parameter("days", "间隔天数", FieldType.NUMBER, true));
        when(other.services()).thenReturn(List.of(days, new BusinessService("secret", "私有服务", List.of(), null, true, false)));
        when(provider.services()).thenReturn(List.of(days));
        var design = service(List.of(other, provider));
        var path = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3, true);
        var partner = new FeaturePath(4L, "销售", 2, 5L, "订单", 1, 6L, "sales/order/contract", "合同", 1, true);
        when(features.findVisiblePaths(any())).thenReturn(List.of(path, partner));
        var catalog = design.businesses();
        verify(features).findVisiblePaths(Set.of(path.featureKey(), partner.featureKey()));
        verify(features, never()).findBoundPath(any());
        var services = catalog.getFirst().getServices();
        assertEquals(List.of("sample:daysBetween", "partner:daysBetween"), services.stream().map(BusinessServiceVO::key).toList());
        assertEquals("销售", services.getLast().domainName());
        assertEquals("合同单据", services.getLast().ownerName());
        assertEquals(3, catalog.getLast().getServices().size());

        var form = new FlowPageForm();
        form.setBusinessType("sample");
        form.setPageSize(1);
        form.setPageNum(2);
        var page = design.servicePage(form);
        assertEquals(2, page.getTotal());
        assertEquals(List.of(services.getLast()), page.getRecords());
        form.setPageNum(1);
        form.setBusinessTypes(List.of("partner"));
        assertEquals(1, design.servicePage(form).getTotal());
        form.setKeyword("合同单据");
        assertEquals(List.of(services.getLast()), design.servicePage(form).getRecords());
        form.setBusinessTypes(List.of());
        assertEquals(0, design.servicePage(form).getTotal());
        form.setBusinessTypes(List.of("partner"));
        form.setKeyword("私有");
        assertEquals(0, design.servicePage(form).getTotal());
        form.setBusinessType("partner");
        assertEquals("partner:secret", design.servicePage(form).getRecords().getFirst().key());

        var definition = new DesignEntity();
        definition.setBusinessType("sample");
        definition.setModel(FlowRulesTests.MODEL);
        when(designs.selectById(20L)).thenReturn(definition);
        assertEquals(services, design.detail(20L).getBoundBusiness().getServices());
        when(features.findVisiblePaths(any())).thenReturn(List.of(path));
        assertEquals(List.of(services.getFirst()), design.detail(20L).getBoundBusiness().getServices());
        form.setKeyword(null);
        form.setBusinessType("sample");
        assertEquals(0, design.servicePage(form).getTotal());
    }

    @Test
    void oneDesignReadsOnlyItsOwnDynamicBusinessAndPublicProviders() {
        var catalog = mock(WorkflowBusinessCatalog.class);
        var application = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3, true);
        var calendar = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 4L, "demo/office/calendar", "日历", 4, true);
        when(provider.key()).thenReturn("sample");
        when(provider.featureKey()).thenReturn(application.featureKey());
        when(provider.services()).thenReturn(List.of(new BusinessService("push", "转换", List.of(), null, true, true, "2")));
        var other = mock(WorkflowBusiness.class);
        when(other.key()).thenReturn("calendar");
        when(other.featureKey()).thenReturn(calendar.featureKey());
        when(other.services()).thenReturn(List.of(new BusinessService("days", "天数", List.of(), null)));
        when(catalog.serviceProviders("sample")).thenReturn(List.of(provider));
        when(features.findVisiblePaths(Set.of(application.featureKey(), calendar.featureKey()))).thenReturn(List.of(application, calendar));
        var directory = new BusinessDirectory(List.of(other), List.of(catalog));

        var detail = directory.boundBusiness("sample", features);
        assertEquals(List.of("sample:push", "calendar:days"), detail.getServices().stream().map(BusinessServiceVO::key).toList());
        assertEquals(detail.getServices(), directory.selectableServices("sample", features, null));
        var preview = directory.designProviders(features, "sample", null);
        assertEquals(provider, preview.source());
        assertEquals(List.of(provider, other), preview.available());
        verify(catalog, never()).businesses();
        verify(catalog, never()).find(any());
    }

    @Test
    void hiddenBusinessIsOnlyReturnedForExistingDefinition() {
        var definition = new DesignEntity();
        definition.setBusinessType("sample");
        definition.setModel(FlowRulesTests.MODEL);
        when(designs.selectById(20L)).thenReturn(definition);
        var path = new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3, false);
        when(features.findBoundPath(path.featureKey())).thenReturn(java.util.Optional.of(path));
        when(provider.services()).thenReturn(List.of(new BusinessService("fixed", "原有服务", List.of(), null, true, false)));
        var service = service();
        assertTrue(service.businesses().isEmpty());
        var bound = service.detail(20L).getBoundBusiness();
        assertTrue(bound.isDirectoryHidden());
        assertEquals(FieldType.NUMBER, bound.getConditionFields().get("days"));
        assertEquals("sample:fixed", bound.getServices().getFirst().key());
        var form = new FlowPageForm();
        form.setBusinessType("sample");
        assertEquals(0, service.servicePage(form).getTotal());
        form.setDefinitionId(20L);
        assertEquals(bound.getServices(), service.servicePage(form).getRecords());
        form.setBusinessType("other");
        assertThrows(BizException.class, () -> service.servicePage(form));

        var simulation = new SimulationForm();
        simulation.setBusinessType("sample");
        simulation.setVariables(Map.of("days", "4"));
        String model = FlowGraph.versionedModel(FlowRulesTests.MODEL)
                .replace("\"type\":\"message\"", "\"type\":\"service\",\"service\":\"sample:fixed\"");
        simulation.setModel(model);
        assertThrows(BizException.class, () -> service.simulate(simulation));
        simulation.setDefinitionId(20L);
        assertEquals(List.of("first", "other", "last"), service.simulate(simulation).getEdgeIds());
        simulation.setNodeId("long");
        simulation.setModel(model.replace("\"type\":\"service\"", "\"type\":\"script\",\"script\":\"return true;\""));
        when(scripts.preview(eq("return true;"), any())).thenReturn(true);
        assertEquals("true", service.tryScript(simulation).getResult());
        verify(provider, never()).executeService(any(), any(), any());
        var release = new ReleaseEntity();
        privilege(new BusinessDirectory(List.of(provider), List.of())).approvePublication(provider, model, release, 1L);
        assertTrue(release.getAutomationAuthorized());
        verify(features, never()).lockVisibleFeature(any());

        definition.setBusinessType("removed");
        assertEquals(null, service.detail(20L).getBoundBusiness());
    }

    @Test
    void serviceSelectionRequiresAdministratorBeforeLookingUpAnyDefinition() {
        var design = service();
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR)).when(current).checkAdministrator();
        var form = new FlowPageForm();
        form.setBusinessType("sample");
        assertThrows(BizException.class, () -> design.servicePage(form));
        form.setDefinitionId(20L);
        assertThrows(BizException.class, () -> design.servicePage(form));
        verify(designs, never()).selectById(20L);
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
        // 旧版服务节点转换后也必须经过同一管理员校验。
        form.setModel(FlowRulesTests.MODEL.replace("\"type\":\"message\"", "\"type\":\"action\",\"action\":\"createExpense\""));
        assertThrows(IllegalStateException.class, () -> design.simulate(form));
        String currentModel = FlowGraph.versionedModel(FlowRulesTests.MODEL);
        for (String node : List.of("\"type\":\"script\",\"script\":\"return true\"", "\"type\":\"service\",\"service\":\"createExpense\"",
                "\"type\":\"message\",\"messageTemplate\":true")) {
            form.setModel(currentModel.replace("\"type\":\"message\"", node));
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
        var directory = new BusinessDirectory(List.of(), List.of());
        var commands = new DesignTxService(mock(SolutionOwnership.class), mock(WorkspaceGrouping.class), new DesignWriter(designs, releases, bindings, current, directory, null,
                privilege(directory), features), new FlowConverterImpl(), directory, features);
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
