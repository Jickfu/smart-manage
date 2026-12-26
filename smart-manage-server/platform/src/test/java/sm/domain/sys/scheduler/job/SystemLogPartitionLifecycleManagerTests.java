package sm.domain.sys.scheduler.job;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SystemLogPartitionLifecycleManagerTests {
    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-08-10T00:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test
    void archiveMovesOnlyCompleteExpiredMonth() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), any()))
                .thenReturn(List.of("t_sys_login_log_p202601", "t_sys_login_log_p202602"))
                .thenReturn(List.of(), List.of(), List.of(), List.of());
        SystemLogPartitionLifecycleManager manager = manager(jdbcTemplate);

        int archived = manager.archive(settings(180)).archived();

        assertEquals(1, archived);
        verify(jdbcTemplate).execute(
                "ALTER TABLE public.t_sys_login_log DETACH PARTITION public.t_sys_login_log_p202601");
        verify(jdbcTemplate).execute("ALTER TABLE public.t_sys_login_log_history ATTACH PARTITION "
                + "public.t_sys_login_log_p202601 FOR VALUES FROM ('2026-01-01') TO ('2026-02-01')");
    }

    @Test
    void archiveKeepsJobPartitionWithUnknownExecution() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), any()))
                .thenReturn(List.of(), List.of(), List.of(), List.of(),
                        List.of("t_sys_job_log_p202601"));
        when(jdbcTemplate.queryForList(org.mockito.ArgumentMatchers.contains("WHERE status IN"), eq(String.class)))
                .thenReturn(List.of("123 UNKNOWN"));
        SystemLogPartitionLifecycleManager manager = manager(jdbcTemplate);

        var result = manager.archive(settings(90));
        int archived = result.archived();
        assertEquals(List.of("t_sys_job_log_p202601 未决执行实例 123 UNKNOWN"), result.blocked());

        assertEquals(0, archived);
    }

    @Test
    void purgeRecognizesArchivedPartitionWithOnlineTablePrefix() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), any()))
                .thenReturn(List.of("t_sys_login_log_p202501"))
                .thenReturn(List.of(), List.of(), List.of(), List.of());
        SystemLogPartitionLifecycleManager manager = manager(jdbcTemplate);

        int purged = manager.purge(settings(365));

        assertEquals(1, purged);
        verify(jdbcTemplate).execute("DROP TABLE public.t_sys_login_log_p202501");
    }

    @Test
    void purgeRejectsMisleadingName() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), any()))
                .thenReturn(List.of("t_sys_login_log_p202501"));
        var manager = new SystemLogPartitionLifecycleManager(jdbcTemplate, mock(PlatformTransactionManager.class), FIXED_CLOCK);
        assertThrows(IllegalStateException.class, () -> manager.purge(settings(365)));
        verify(jdbcTemplate, org.mockito.Mockito.never()).execute("DROP TABLE public.t_sys_login_log_p202501");
    }

    private static SystemLogPartitionLifecycleManager manager(JdbcTemplate jdbc) {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(), any(), any())).thenReturn(true);
        return new SystemLogPartitionLifecycleManager(jdbc, mock(PlatformTransactionManager.class), FIXED_CLOCK);
    }

    private static SystemLogLifecycleSettings settings(int retentionDays) {
        EnumMap<SystemLogPartitionDefinition, Integer> values = new EnumMap<>(SystemLogPartitionDefinition.class);
        SystemLogPartitionDefinition.VALUES.forEach(definition -> values.put(definition, retentionDays));
        return new SystemLogLifecycleSettings(values, 12);
    }
}
