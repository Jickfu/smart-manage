package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SubmissionMatchTests {
    private final BindingMapper bindings = mock(BindingMapper.class);
    private final OrgReferenceReader organizations = mock(OrgReferenceReader.class);
    private final WorkflowBusiness provider = mock(WorkflowBusiness.class);
    private final SubmissionService submissions = new SubmissionService(null, bindings, null, null, null, null, organizations, null, null, null);

    private BindingEntity binding(int priority, Long orgId) {
        var item = new BindingEntity();
        item.setPriority(priority);
        item.setOrgId(orgId);
        item.setIncludeChildren(false);
        return item;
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
