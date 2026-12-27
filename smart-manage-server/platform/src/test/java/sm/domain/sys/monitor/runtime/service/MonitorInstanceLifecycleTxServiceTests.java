package sm.domain.sys.monitor.runtime.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MonitorInstanceLifecycleTxServiceTests {
    @Test
    void retireClosesEveryActiveIncidentAndSkipsUnsentFaultNotifications() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForList(contains("FOR UPDATE"), eq(String.class), eq("instance1"), eq(42L))).thenReturn(List.of("instance1"));
        new MonitorInstanceLifecycleTxService(jdbc, mock(MonitorInstanceRegistry.class)).retire("instance1", 42L);
        verify(jdbc, times(3)).update(anyString(), any(Object[].class));
        verify(jdbc).update(contains("SET status='CLOSED'"), eq("instance1"));
        verify(jdbc, never()).update(contains("rule_code='INSTANCE_OFFLINE'"), any(Object[].class));
        verify(jdbc).update(contains("alert_notification"), eq("instance1"));
    }

    @Test
    void locksCatalogBeforeCheckingIfInstanceHasRejoined() {
        var jdbc = mock(JdbcTemplate.class);
        var registry = mock(MonitorInstanceRegistry.class);
        when(jdbc.queryForList(contains("FOR UPDATE"), eq(String.class), eq("instance1"), eq(42L))).thenReturn(List.of("instance1"));
        when(registry.hasRegistration("instance1")).thenReturn(true);
        var service = new MonitorInstanceLifecycleTxService(jdbc, registry);
        assertThrows(BizException.class, () -> service.retire("instance1", 42L));
        var order = inOrder(jdbc, registry);
        order.verify(jdbc).queryForList(contains("FOR UPDATE"), eq(String.class), eq("instance1"), eq(42L));
        order.verify(registry).hasRegistration("instance1");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
