package sm.domain.sys.monitor.runtime.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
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
        new MonitorInstanceLifecycleTxService(jdbc).retire("instance1");
        verify(jdbc, times(3)).update(anyString(), any(Object[].class));
        verify(jdbc).update(contains("SET status='CLOSED'"), eq("instance1"));
        verify(jdbc, never()).update(contains("rule_code='INSTANCE_OFFLINE'"), any(Object[].class));
        verify(jdbc).update(contains("alert_notification"), eq("instance1"));
    }
}
