package sm.domain.sys.scheduler.singleton.service;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.scheduler.singleton.contract.SingletonTaskDefinition;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SingletonControlPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private final SingletonTaskAccessor accessor = new SingletonTaskAccessor(database.jdbc.getDataSource());
    private final String number = "test:" + UUID.randomUUID();
    private final String runId = UUID.randomUUID().toString();

    @BeforeEach
    void prepare() {
        assertTrue(System.getProperty("smartManage.testDbUrl").contains("/smart_manage_verify_"));
        accessor.register(new SingletonTaskDefinition(number, "命令并发", "scheduler", "测试", true, false, 8));
    }

    @AfterEach
    void cleanup() {
        if (!System.getProperty("smartManage.testDbUrl").contains("/smart_manage_verify_")) {
            return;
        }
        database.jdbc.update("DELETE FROM t_sys_singleton_event WHERE task_number=?", number);
        database.jdbc.update("DELETE FROM t_sys_singleton_task WHERE number=?", number);
    }

    @Test
    void onlyRealTransitionsAdvanceVersionAndAppendEvents() throws Exception {
        database.verifyContention(() -> assertEquals(1, accessor.control(number, 0, true)),
                () -> assertEquals(0, accessor.control(number, 0, true), "等待后不能重复启动"));
        database.transaction.executeWithoutResult(status -> {
            assertEquals(0, accessor.control(number, 0, false), "旧版本不能停止");
            assertEquals(0, accessor.control(number, 1, true), "相同期望不能重复启动");
            assertEquals(1, accessor.control(number, 1, false));
            assertEquals(0, accessor.control(number, 2, false), "相同期望不能重复停止");
            database.jdbc.update("UPDATE t_sys_singleton_task SET state='STOPPING',owner_instance_id='node-a' WHERE number=?", number);
            assertEquals(0, accessor.control(number, 2, true), "资源收束中不能重新启动");
        });
        assertEquals(2, accessor.find(number).getVersion());
        assertEquals(2, accessor.events(number).size());
    }

    @Test
    void heartbeatExpiryWhileWaitingForRowLockRejectsBusinessWrite() throws Exception {
        database.jdbc.update("""
                UPDATE t_sys_singleton_task SET requested=true,state='RUNNING',owner_instance_id='node-a',
                    run_id=?,generation=1,heartbeat_at=localtimestamp WHERE number=?
                """, runId, number);
        // 在第二个事务已等待时才将心跳置于过期边界，事务起始时刻仍会判为有效。
        database.verifyContention(this::lockTask,
                () -> assertThrows(IllegalStateException.class, () -> accessor.guard(number, runId, 1)),
                () -> database.jdbc.update("""
                        UPDATE t_sys_singleton_task SET heartbeat_at=clock_timestamp()::timestamp-interval '15 seconds' WHERE number=?
                        """, number));
    }

    @Test
    void queuedCommandUsesActualEventTimeAndKeepsOnlyLatestWindow() throws Exception {
        database.jdbc.update("""
                INSERT INTO t_sys_singleton_event(task_number,event_type)
                SELECT ?, 'STOPPED' FROM generate_series(1,199)
                """, number);
        database.verifyContention(this::lockTask, () -> assertEquals(1, accessor.control(number, 0, true)),
                () -> SingletonTaskAccessor.event(database.jdbc, number, "STOPPED", "node-a", runId, null));
        var events = accessor.events(number);
        assertEquals(200, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_singleton_event WHERE task_number=?", Integer.class, number));
        assertEquals(200, events.size());
        assertEquals("START_REQUESTED", events.getFirst().eventType());
        assertEquals(runId, events.get(1).runId());
        assertFalse(events.getFirst().occurredAt().isBefore(events.get(1).occurredAt()));
    }

    private void lockTask() {
        database.jdbc.queryForObject("SELECT number FROM t_sys_singleton_task WHERE number=? FOR UPDATE", String.class, number);
    }
}
