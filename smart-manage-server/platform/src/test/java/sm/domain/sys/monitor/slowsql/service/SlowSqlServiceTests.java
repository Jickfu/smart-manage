package sm.domain.sys.monitor.slowsql.service;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.common.service.MonitorRoutingGateway;
import sm.domain.sys.monitor.slowsql.model.form.SlowSqlCommandForm;
import sm.domain.sys.monitor.slowsql.model.form.SlowSqlTargetForm;
import sm.domain.sys.monitor.slowsql.model.vo.SlowSqlSnapshotVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SlowSqlServiceTests {
    private final UUID startupId = UUID.randomUUID();
    private MonitorInstanceRegistry instanceRegistry;
    private MonitorRoutingGateway routingGateway;
    private SlowSqlStatAccessor accessor;
    private SlowSqlService service;

    @BeforeEach
    void setUp() {
        instanceRegistry = mock(MonitorInstanceRegistry.class);
        accessor = mock(SlowSqlStatAccessor.class);
        routingGateway = mock(MonitorRoutingGateway.class);
        service = new SlowSqlService(instanceRegistry, routingGateway, accessor);
        when(instanceRegistry.currentInstanceId()).thenReturn("instance1");
        MonitorInstanceRegistry.RegisteredInstance instance = new MonitorInstanceRegistry.RegisteredInstance();
        instance.setInstanceId("instance1");
        instance.setStartupId(startupId);
        when(instanceRegistry.require("instance1", startupId)).thenReturn(instance);
        when(instanceRegistry.isCurrent(instance)).thenReturn(true);
    }

    @Test
    void updateThresholdChangesLocalStatFilter() {
        SlowSqlCommandForm form = new SlowSqlCommandForm();
        form.setInstanceId("instance1");
        form.setStartupId(startupId);
        form.setThresholdMs(1500L);
        SlowSqlSnapshotVO expected = new SlowSqlSnapshotVO();
        when(accessor.updateThreshold("instance1", 1500L)).thenReturn(expected);

        SlowSqlSnapshotVO result = service.updateThreshold(form);

        assertSame(expected, result);
        verify(instanceRegistry).checkCurrentStartup(startupId);
        verify(accessor).updateThreshold("instance1", 1500L);
    }

    @Test
    void clearClearsLocalStatistics() {
        SlowSqlTargetForm form = new SlowSqlTargetForm();
        form.setInstanceId("instance1");
        form.setStartupId(startupId);
        SlowSqlSnapshotVO expected = new SlowSqlSnapshotVO();
        when(accessor.clear("instance1")).thenReturn(expected);

        SlowSqlSnapshotVO result = service.clear(form);

        assertSame(expected, result);
        verify(instanceRegistry).checkCurrentStartup(startupId);
        verify(accessor).clear("instance1");
    }

    @Test
    void oldStartupCannotChangeStatisticsOnEitherEntryPoint() {
        SlowSqlCommandForm command = new SlowSqlCommandForm();
        command.setInstanceId("instance1");
        command.setThresholdMs(2000L);
        command.setStartupId(startupId);
        doThrow(new BizException(ResultEnum.DATA_CONFLICT, "目标实例已重启"))
                .when(instanceRegistry).checkCurrentStartup(startupId);

        assertThrows(BizException.class, () -> service.clear(command));
        assertThrows(BizException.class, () -> service.localClear(command));
        assertThrows(BizException.class, () -> service.updateThreshold(command));
        assertThrows(BizException.class, () -> service.localUpdateThreshold(command));
        verifyNoInteractions(accessor, routingGateway);
    }

    @Test
    void remoteRoutingPreservesTheChosenStartup() {
        SlowSqlTargetForm form = new SlowSqlTargetForm();
        form.setInstanceId("instance2");
        form.setStartupId(startupId);
        var restarted = new MonitorInstanceRegistry.RegisteredInstance();
        restarted.setInstanceId("instance2");
        restarted.setStartupId(startupId);
        when(instanceRegistry.require("instance2", startupId)).thenReturn(restarted);

        service.clear(form);

        verify(routingGateway).post(restarted, "/sys/monitor/internal/slow-sql/clear", form, SlowSqlSnapshotVO.class);
        assertSame(startupId, form.getStartupId());
        verifyNoInteractions(accessor);
    }
}
