package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SubmissionMatchTests {
    private final BindingMapper bindings = mock(BindingMapper.class);
    private final OrgReferenceReader organizations = mock(OrgReferenceReader.class);
    private final WorkflowBusiness provider = mock(WorkflowBusiness.class);
    private final SubmissionService submissions = new SubmissionService(null, bindings, null, null, null, null, organizations, null, null, null);
    private final ReleaseMapper releases = mock(ReleaseMapper.class);
    private final BusinessDirectory businesses = mock(BusinessDirectory.class);
    private final FlowPrivilegeService privilege = mock(FlowPrivilegeService.class);
    private final WorkflowReadinessService readiness = new WorkflowReadinessService(bindings, releases, businesses, organizations, privilege);

    private BindingEntity binding(int priority, Long orgId) {
        var item = new BindingEntity();
        item.setPriority(priority);
        item.setOrgId(orgId);
        item.setIncludeChildren(false);
        return item;
    }

    @Test
    void readinessStopsBeforeAnUnreachableParentButChecksAllBindingsOnActivation() {
        var local = binding(100, 11L);
        var parent = binding(1, 10L);
        parent.setIncludeChildren(true);
        var routes = List.of(local, parent);
        assertEquals(List.of(local), WorkflowReadinessService.candidates(routes, 11L, organizations).routes());
        assertEquals(routes, WorkflowReadinessService.candidates(routes, null, organizations).routes());
        verifyNoInteractions(organizations);
    }

    @Test
    void readinessReportsAConditionalFailureOnlyWhenAnotherRouteRemainsUsable() {
        var parent = binding(100, 10L);
        parent.setName("上级审批");
        parent.setReleaseId(1L);
        parent.setIncludeChildren(true);
        parent.setCondition("{\"field\":\"days\",\"operator\":\"GT\",\"value\":\"3\"}");
        var fallback = binding(10, 11L);
        fallback.setReleaseId(2L);
        var release = new ReleaseEntity();
        release.setBusinessType("leave");
        release.setModel("{\"businessRevision\":\"1\"}");
        when(businesses.requireDesign("leave")).thenReturn(provider);
        when(releases.selectById(2L)).thenReturn(release);
        when(privilege.reviewRelease(provider, release, true)).thenReturn(mock(FlowGraph.class));
        when(bindings.selectList(any())).thenReturn(List.of(parent, fallback));
        when(organizations.requireScopeIds(10L, true)).thenReturn(List.of(10L, 11L));
        when(organizations.requireAvailable(10L)).thenThrow(FlowRules.invalid("组织已停用"));
        var result = readiness.inspect("leave", 1, 11L, WorkflowBusiness.BusinessService::code);
        assertEquals(1, result.candidates());
        assertTrue(result.conditional());
        assertTrue(result.warnings().getFirst().contains("上级审批"));

        // 高优先级项也可能命中，低优先级的无条件兜底并非一定执行。
        fallback.setPriority(110);
        fallback.setCondition(parent.getCondition());
        parent.setCondition(null);
        when(bindings.selectList(any())).thenReturn(List.of(fallback, parent));
        assertEquals(1, readiness.inspect("leave", 1, 11L, WorkflowBusiness.BusinessService::code).warnings().size());
        when(bindings.selectList(any())).thenReturn(List.of(parent));
        assertThrows(BizException.class, () -> readiness.inspect("leave", 1, 11L, WorkflowBusiness.BusinessService::code));
        parent.setCondition(fallback.getCondition());
        assertThrows(BizException.class, () -> readiness.inspect("leave", 1, 11L, WorkflowBusiness.BusinessService::code));
        // 不指定任职组织时，上线仍须核实全部绑定，不能跳过缺失的流程版本。
        when(bindings.selectList(any())).thenReturn(List.of(fallback, parent));
        assertThrows(BizException.class, () -> readiness.lockAndInspect("leave", 1, WorkflowBusiness.BusinessService::code));
        verify(bindings).shareBusiness("leave");
    }

    @Test
    void activationAndConfigurationRecheckTheBindingOrganizationEvenWithoutAnApplicant() {
        var disabled = binding(90, 10L);
        disabled.setReleaseId(1L);
        when(bindings.selectList(any())).thenReturn(List.of(disabled));
        when(businesses.requireDesign("travel")).thenReturn(provider);
        release(1L);
        when(organizations.requireAvailable(10L)).thenThrow(FlowRules.invalid("组织已停用"));
        assertThrows(BizException.class, () -> readiness.inspect("travel", 1, null, SubmissionMatchTests::resolveTarget));
        assertThrows(BizException.class, () -> readiness.lockAndInspect("travel", 1, SubmissionMatchTests::resolveTarget));
        verifyNoInteractions(privilege);
    }

    @Test
    void brokenConditionalTargetsDoNotBlockAWorkingFallbackOrLeakPartialResults() {
        var conditional = binding(100, 11L);
        conditional.setName("大额申请");
        conditional.setCondition("金额条件");
        conditional.setReleaseId(1L);
        var fallback = binding(10, 11L);
        fallback.setReleaseId(2L);
        when(bindings.selectList(any())).thenReturn(List.of(conditional, fallback));
        when(businesses.requireDesign("travel")).thenReturn(provider);
        var first = release(1L);
        var second = release(2L);
        when(first.versionedWrites()).thenReturn(List.of(new FlowGraph.WriteNode("预留", write("reserve")), new FlowGraph.WriteNode("报销", write("expense"))));
        when(second.versionedWrites()).thenReturn(List.of(new FlowGraph.WriteNode("登记", write("record"))));
        var result = readiness.inspect("travel", 1, 11L, SubmissionMatchTests::resolveTarget);
        assertEquals(1, result.candidates());
        assertEquals(List.of("record"), result.targets());
        assertEquals(1, result.automatic().size());
        assertEquals("登记", result.automatic().getFirst().node());
        assertEquals("1", result.automatic().getFirst().revision());
        assertTrue(result.warnings().getFirst().contains("目标版本已变化"));
        assertThrows(BizException.class, () -> readiness.lockAndInspect("travel", 1, SubmissionMatchTests::resolveTarget));
        when(bindings.selectList(any())).thenReturn(List.of(conditional));
        assertThrows(BizException.class, () -> readiness.inspect("travel", 1, 11L, SubmissionMatchTests::resolveTarget));
    }

    private FlowGraph release(long id) {
        var release = new ReleaseEntity();
        release.setId(id);
        release.setBusinessType("travel");
        release.setModel("{\"businessRevision\":\"1\"}");
        var graph = mock(FlowGraph.class);
        when(releases.selectById(id)).thenReturn(release);
        when(privilege.reviewRelease(provider, release, true)).thenReturn(graph);
        return graph;
    }

    private static WorkflowBusiness.BusinessService write(String code) {
        return new WorkflowBusiness.BusinessService(code, code, List.of(), null, true, true, "1");
    }

    private static String resolveTarget(WorkflowBusiness.BusinessService service) {
        if (service.code().equals("expense")) {
            throw FlowRules.invalid("目标版本已变化");
        }
        return service.code();
    }

    @Test
    void readinessDistinguishesAConditionalFallbackFromACertainTie() {
        var conditional = binding(90, 11L);
        conditional.setCondition("金额条件");
        var local = binding(90, 11L);
        var global = binding(90, null);
        var routes = List.of(conditional, local, global);
        assertThrows(BizException.class, () -> WorkflowReadinessService.candidates(routes, 11L, organizations).routes());
        conditional.setPriority(100);
        var candidates = WorkflowReadinessService.candidates(routes, 11L, organizations);
        assertEquals(List.of(conditional), candidates.routes());
        assertEquals(1, candidates.warnings().size());
        conditional.setPriority(90);
        assertEquals(List.of(local), WorkflowReadinessService.candidates(List.of(conditional, local), 11L, organizations).routes());
        assertEquals(List.of(global), WorkflowReadinessService.candidates(routes, 12L, organizations).routes());
    }

    @Test
    void aDisabledParentOnALowerPriorityCannotBlockTheWinningChild() {
        var local = binding(100, 11L);
        var parent = binding(1, 10L);
        parent.setIncludeChildren(true);
        when(bindings.selectList(any())).thenReturn(List.of(local, parent));
        when(organizations.requireScopeIds(10L, true)).thenReturn(List.of(10L, 11L));
        when(organizations.requireAvailable(10L)).thenThrow(FlowRules.invalid("组织已停用或已封存"));

        assertEquals(local, submissions.match(provider, 11L, Map.of()));
        verifyNoInteractions(organizations);
    }

    @Test
    void disabledParentOnlyBlocksWhenItsStartConditionMatches() {
        var conditional = binding(100, 10L);
        conditional.setIncludeChildren(true);
        conditional.setCondition("{\"field\":\"days\",\"operator\":\"GT\",\"value\":\"3\"}");
        var fallback = binding(10, 11L);
        when(bindings.selectList(any())).thenReturn(List.of(conditional, fallback));
        when(organizations.requireScopeIds(10L, true)).thenReturn(List.of(10L, 11L));
        when(organizations.requireAvailable(10L)).thenThrow(FlowRules.invalid("组织已停用或已封存"));
        when(provider.conditionFields()).thenReturn(Map.of("days", WorkflowBusiness.FieldType.NUMBER));

        assertEquals(fallback, submissions.match(provider, 11L, Map.of("days", "2")));
        var failure = assertThrows(BizException.class, () -> submissions.match(provider, 11L, Map.of("days", "4")));
        assertTrue(failure.getMessage().contains("组织已停用"));
    }

    @Test
    void lowerPriorityRemainsEligibleUntilAnOrganizationAndConditionMatch() {
        var conditional = binding(90, 11L);
        conditional.setCondition("{\"field\":\"days\",\"operator\":\"GT\",\"value\":\"3\"}");
        var fallback = binding(10, null);
        when(provider.conditionFields()).thenReturn(Map.of("days", WorkflowBusiness.FieldType.NUMBER));
        when(bindings.selectList(any())).thenReturn(List.of(binding(100, 12L), conditional, fallback));

        assertEquals(fallback, submissions.match(provider, 11L, Map.of("days", "2")));
        assertEquals(conditional, submissions.match(provider, 11L, Map.of("days", "4")));
    }

    @Test
    void localAndGlobalMatchesAtTheSameHighestPriorityStillConflict() {
        when(bindings.selectList(any())).thenReturn(List.of(binding(100, 11L), binding(100, null), binding(1, 11L)));

        var failure = assertThrows(BizException.class, () -> submissions.match(provider, 11L, Map.of()));
        assertTrue(failure.getMessage().contains("存在多个相同最高优先级的方案"));
    }
}
