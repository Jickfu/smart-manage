package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.mapper.TaskMapper;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class WorkflowWorkerServiceTests {
    @Test
    void assignmentAuditGroupsByOrganizationAndRechecksInTaskOrder() {
        var members = mock(OrganizationMemberReader.class);
        var execution = new ExecutionWriter(null, null, null, null, null, null, members, null);
        var tasks = mock(TaskMapper.class);
        var commands = mock(RuntimeTxService.class);
        var worker = new WorkflowWorkerService(null, tasks, null, commands, execution, null);
        var moved = seat(2L, 12L, 101L);
        var missing = seat(3L, 13L, null);
        var disabled = seat(4L, 11L, 102L);
        when(tasks.selectList(any())).thenReturn(List.of(seat(1L, 11L, 101L), moved, missing, disabled, seat(5L, 11L, 101L)));
        when(members.resolveMembers(11L, Set.of(101L, 102L), Set.of(), false)).thenReturn(List.of(101L));
        when(members.resolveMembers(12L, Set.of(101L), Set.of(), false)).thenReturn(List.of());

        worker.inspectAssignments();

        verify(members).resolveMembers(11L, Set.of(101L, 102L), Set.of(), false);
        verify(members).resolveMembers(12L, Set.of(101L), Set.of(), false);
        var order = inOrder(commands);
        order.verify(commands).unavailable(moved);
        order.verify(commands).unavailable(missing);
        order.verify(commands).unavailable(disabled);
        verifyNoMoreInteractions(members, commands);
    }

    @Test
    void allFiveHundredApprovalSeatsNeedOneMembershipQuery() {
        var members = mock(OrganizationMemberReader.class);
        var execution = new ExecutionWriter(null, null, null, null, null, null, members, null);
        var people = LongStream.rangeClosed(1, 500).boxed().toList();
        var seats = people.stream().map(id -> seat(id, 11L, id)).toList();
        when(members.resolveMembers(11L, Set.copyOf(people), Set.of(), false)).thenReturn(people.subList(0, 499));

        assertTrue(execution.unavailableSeatIds(11L, List.of()).isEmpty());
        assertEquals(Set.of(500L), execution.unavailableSeatIds(11L, seats));
        verify(members).resolveMembers(11L, Set.copyOf(people), Set.of(), false);
        verifyNoMoreInteractions(members);
    }

    private TaskEntity seat(Long id, Long orgId, Long userId) {
        var task = new TaskEntity();
        task.setId(id);
        task.setOrgId(orgId);
        task.setAssigneeId(userId);
        return task;
    }

    @Test
    void failedSuspensionDoesNotBlockOtherInstancesAndLosingWorkerStops() {
        var instances = mock(InstanceMapper.class);
        var commands = mock(RuntimeTxService.class);
        var worker = new WorkflowWorkerService(instances, null, null, commands, null, null);
        var failed = pending(11L);
        var next = pending(12L);
        when(instances.selectList(any())).thenReturn(List.of(failed, next));
        when(commands.progress(failed, null)).thenThrow(new IllegalStateException("推进失败"));
        doThrow(new IllegalStateException("登记失败")).when(commands).failure(eq(failed), any());
        // 第二个实例已经由其他工作者推进，本工作者不再加载新版本并抢占后续步骤。
        when(commands.progress(next, null)).thenReturn(null);
        worker.advancePending();
        verify(commands).progress(failed, null);
        verify(commands).failure(eq(failed), any());
        verify(commands).progress(next, null);
        verify(instances).selectList(any());
        verifyNoMoreInteractions(instances, commands);
    }

    private InstanceEntity pending(Long id) {
        var state = new InstanceEntity();
        state.setId(id);
        state.setStatus("RUNNING");
        state.setPending("ROUTE");
        return state;
    }
}
