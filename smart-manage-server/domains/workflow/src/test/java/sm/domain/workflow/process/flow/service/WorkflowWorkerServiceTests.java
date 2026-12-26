package sm.domain.workflow.process.flow.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class WorkflowWorkerServiceTests {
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
