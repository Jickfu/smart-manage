package sm.domain.sys.scheduler.job;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.system.time.BusinessTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SystemLogPartitionLifecyclePostgresTests {
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private SystemLogPartitionLifecycleManager manager;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        assertTrue(jdbc.queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
        var transactions = new DataSourceTransactionManager(source);
        transaction = new TransactionTemplate(transactions);
        // 生命周期用独立的早期月份，不能归档性能和查询测试的分区。
        manager = new SystemLogPartitionLifecycleManager(jdbc, transactions,
                Clock.fixed(Instant.parse("1908-01-01T00:00:00Z"), BusinessTime.ZONE));
    }

    @Test
    void repairsHoleWithoutMovingDefaultDataAndChecksActualBounds() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute("SET LOCAL DateStyle = 'ISO, DMY'");
            jdbc.execute("SET LOCAL TIME ZONE 'America/New_York'");
            var month = jdbc.queryForObject("SELECT date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai')::date", LocalDate.class);
            for (String parent : List.of("login_log", "operate_log", "script_log", "sql_log", "job_log", "openapi_invocation_log", "inbox_recipient")) {
                for (int offset = 0; offset <= 6; offset++) {
                    var target = month.plusMonths(offset);
                    assertEquals(true, jdbc.queryForObject("SELECT public.sm_partition_matches(?,?,?)", Boolean.class,
                            "t_sys_" + parent, "t_sys_" + parent + "_p" + suffix(target), target));
                }
            }
            // 只有新进入窗口的最远月缺失允许延迟到月初两点，维护函数不受告警宽限影响。
            jdbc.execute("DROP TABLE t_sys_login_log_p" + suffix(month.plusMonths(6)));
            assertEquals(month.atTime(2, 0), jdbc.queryForObject(
                    "SELECT alert_after FROM public.sm_partition_issues() WHERE parent_name='t_sys_login_log' AND month_start=?",
                    java.time.LocalDateTime.class, month.plusMonths(6)));
            assertEquals(1, jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class));
            var gap = month.plusMonths(3);
            var conflict = month.plusMonths(4);
            String parent = "t_sys_login_log";
            String partition = parent + "_p" + suffix(gap);
            String missing = parent + "_p" + suffix(conflict);
            jdbc.execute("DROP TABLE " + partition + ", " + missing);
            jdbc.update("INSERT INTO t_sys_login_log(id,create_time,event_type) VALUES (-88001,?, 'LOGIN_SUCCESS')", conflict);
            assertEquals(1, jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_login_log_default WHERE id=-88001", Integer.class));
            assertEquals(List.of(conflict), jdbc.queryForList("SELECT month_start FROM public.sm_partition_issues() WHERE parent_name='t_sys_login_log' AND month_start IS NOT NULL", LocalDate.class));
            assertEquals(0, jdbc.queryForObject("SELECT count(alert_after) FROM public.sm_partition_issues() WHERE parent_name='t_sys_login_log'", Integer.class));
            jdbc.update("DELETE FROM t_sys_login_log_default WHERE id=-88001");
            assertEquals(1, jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class));
            jdbc.execute("ALTER TABLE " + partition + " RENAME TO partition_wrong_month");
            jdbc.execute("CREATE TABLE " + partition + " PARTITION OF t_sys_login_log FOR VALUES FROM ('1899-01-01') TO ('1899-02-01')");
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM public.sm_partition_issues() WHERE parent_name='t_sys_login_log' AND month_start=?", Integer.class, gap));
            assertEquals(0, jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class));
        });
    }

    @Test
    void completeWindowNeedsNoExclusiveMaintenanceLock() {
        transaction.executeWithoutResult(status -> {
            jdbc.execute("SELECT public.sm_lock_partition_maintenance()");
            // 另一节点持有维护锁时，完整窗口只做只读检查。
            assertEquals(0, CompletableFuture.supplyAsync(
                    () -> jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class))
                    .orTimeout(6, TimeUnit.SECONDS).join());
        });
    }

    @Test
    void concurrentMaintenanceOnlyCreatesOneCopy() throws Exception {
        var month = jdbc.queryForObject("SELECT date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai')::date", LocalDate.class);
        jdbc.execute("DROP TABLE public.t_sys_inbox_recipient_p" + suffix(month.plusMonths(2)));
        try {
            // 用第三个连接先持有事务锁，确认两个补建者都已排队再释放，稳定覆盖锁升级死锁。
            var attempts = new ArrayList<CompletableFuture<Integer>>();
            transaction.executeWithoutResult(status -> {
                jdbc.execute("SELECT public.sm_lock_partition_maintenance()");
                for (int node = 0; node < 2; node++) {
                    attempts.add(CompletableFuture.supplyAsync(() -> jdbc.queryForObject("SELECT public.sm_maintain_partitions()", Integer.class)));
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
                while (System.nanoTime() < deadline) {
                    if (jdbc.queryForObject("""
                        SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND NOT granted
                            AND database=(SELECT oid FROM pg_database WHERE datname=current_database())
                            AND classid=193654 AND objid=1
                        """, Integer.class) == 2) {
                        return;
                    }
                    java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
                }
                fail("两个补建任务未同时到达维护锁");
            });
            assertEquals(1, attempts.getFirst().get(8, TimeUnit.SECONDS) + attempts.getLast().get(8, TimeUnit.SECONDS));
        } finally {
            jdbc.execute("SELECT public.sm_maintain_partitions()");
        }
    }

    @Test
    void archiveRollsBackOnlyFailedMonthAndPurgeRejectsIncorrectBounds() {
        try {
            jdbc.execute("CREATE TABLE t_sys_login_log_p190601 PARTITION OF t_sys_login_log FOR VALUES FROM ('1906-01-01') TO ('1906-02-01')");
            jdbc.execute("CREATE TABLE t_sys_login_log_p190602 PARTITION OF t_sys_login_log FOR VALUES FROM ('1906-02-01') TO ('1906-03-01')");
            jdbc.execute("CREATE TABLE occupied_history_month PARTITION OF t_sys_login_log_history FOR VALUES FROM ('1906-02-01') TO ('1906-03-01')");
            assertThrows(DataAccessException.class, () -> manager.archive(settings()));
            assertTrue(jdbc.queryForObject("SELECT public.sm_partition_matches('t_sys_login_log_history','t_sys_login_log_p190601','1906-01-01')", Boolean.class));
            assertTrue(jdbc.queryForObject("SELECT public.sm_partition_matches('t_sys_login_log','t_sys_login_log_p190602','1906-02-01')", Boolean.class));
            jdbc.execute("ALTER TABLE occupied_history_month RENAME TO t_sys_login_log_p190603");
            assertThrows(IllegalStateException.class, () -> manager.purge(settings()));
            assertTrue(jdbc.queryForObject("SELECT public.sm_partition_matches('t_sys_login_log_history','t_sys_login_log_p190603','1906-02-01')", Boolean.class));
        } finally {
            jdbc.execute("DROP TABLE IF EXISTS t_sys_login_log_p190601,t_sys_login_log_p190602,t_sys_login_log_p190603,occupied_history_month");
        }
    }

    @Test
    void protectsBothUnsettledStatesUntilReconciled() {
        try {
            jdbc.execute("CREATE TABLE t_sys_job_log_p190701 PARTITION OF t_sys_job_log FOR VALUES FROM ('1907-01-01') TO ('1907-02-01')");
            jdbc.execute("INSERT INTO t_sys_job_log(id,start_time,status,domain_id,domain_name,app_id,app_name) VALUES(-88002,'1907-01-01','RUNNING',1,'verify',1,'verify')");
            assertEquals(1, manager.archive(settings()).blocked().size());
            jdbc.update("UPDATE t_sys_job_log_p190701 SET status='UNKNOWN'");
            assertEquals(1, manager.archive(settings()).blocked().size());
            jdbc.update("UPDATE t_sys_job_log_p190701 SET status='SUCCESS'");
            assertEquals(1, manager.archive(settings()).archived());
            assertEquals(1, manager.purge(settings()));
        } finally {
            jdbc.execute("DROP TABLE IF EXISTS t_sys_job_log_p190701");
        }
    }

    private static String suffix(LocalDate date) {
        return date.format(DateTimeFormatter.ofPattern("yyyyMM"));
    }

    private static SystemLogLifecycleSettings settings() {
        var days = new EnumMap<SystemLogPartitionDefinition, Integer>(SystemLogPartitionDefinition.class);
        SystemLogPartitionDefinition.VALUES.forEach(definition -> days.put(definition, 90));
        return new SystemLogLifecycleSettings(days, 12);
    }
}
