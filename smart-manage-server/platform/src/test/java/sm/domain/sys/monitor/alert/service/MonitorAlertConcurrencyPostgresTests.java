package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用真实 partial unique index 验证多实例同时触发的收敛语义。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MonitorAlertConcurrencyPostgresTests {
    private static final String SCOPE_ID = "verify-concurrent-host";
    private JdbcTemplate jdbcTemplate;
    private TransactionTemplate transactionTemplate;
    private long ruleId;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"),
                System.getProperty("smartManage.testDbPassword"));
        jdbcTemplate = new JdbcTemplate(dataSource);
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        ruleId = jdbcTemplate.queryForObject(
                "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='HOST_CPU_HIGH'", Long.class);
    }

    private int version(long id) {
        return jdbcTemplate.queryForObject("SELECT version FROM t_sys_monitor_alert_rule WHERE id=?", Integer.class, id);
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM t_sys_monitor_alert_rule_recipient WHERE id=-9300001");
        jdbcTemplate.update(
                "DELETE FROM t_sys_monitor_alert_notification WHERE incident_id IN (SELECT id FROM"
                        + " t_sys_monitor_alert_incident WHERE scope_id=?)",
                SCOPE_ID);
        jdbcTemplate.update("DELETE FROM t_sys_monitor_alert_incident WHERE scope_id=?", SCOPE_ID);
        jdbcTemplate.update("DELETE FROM t_sys_monitor_instance WHERE instance_id=?", SCOPE_ID);
        jdbcTemplate.update("UPDATE t_sys_monitor_alert_rule SET enabled=true,email_enabled=false WHERE id=?", ruleId);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void lateSenderCannotOverwriteAnotherWorkersReclaimedNotification(boolean oldSucceeded) throws Exception {
        jdbcTemplate.update("UPDATE t_sys_monitor_alert_rule SET email_enabled=true WHERE id=?", ruleId);
        jdbcTemplate.update("""
                INSERT INTO t_sys_monitor_alert_rule_recipient(id,rule_id,user_id,create_time)
                SELECT -9300001,?,id,LOCALTIMESTAMP FROM t_sys_user WHERE username='administrator'
                ON CONFLICT (rule_id,user_id) DO NOTHING
                """, ruleId);
        var evaluation = new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, BigDecimal.ONE,
                BigDecimal.ONE, true, 0, BigDecimal.ZERO, 1800, version(ruleId), "验证超时重领");
        transactionTemplate.executeWithoutResult(
                status -> new MonitorAlertStateTxService(jdbcTemplate).evaluate(evaluation));
        long notificationId = jdbcTemplate.queryForObject("""
                UPDATE t_sys_monitor_alert_notification SET next_attempt_time=LOCALTIMESTAMP
                WHERE incident_id=(SELECT id FROM t_sys_monitor_alert_incident WHERE scope_id=?) RETURNING id
                """, Long.class, SCOPE_ID);
        var oldSender = mock(EmailNotificationSender.class);
        var nextSender = mock(EmailNotificationSender.class);
        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        when(oldSender.enqueue(any())).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(resume.await(15, TimeUnit.SECONDS));
            if (!oldSucceeded) {
                throw new IllegalStateException("首次入队超时");
            }
            return 100L;
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(new MonitorAlertNotifier(
                    jdbcTemplate, oldSender, new MonitorMetricValueFormatter())::dispatch);
            try {
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                jdbcTemplate.update("""
                        UPDATE t_sys_monitor_alert_notification SET claimed_time=LOCALTIMESTAMP-interval '6 minutes'
                        WHERE id=?
                        """, notificationId);
                when(nextSender.enqueue(any())).thenAnswer(invocation -> {
                    // 第二个实例已重领但尚未完成，旧实例此时仅靠 PROCESSING 条件仍能错误写回。
                    resume.countDown();
                    first.get(10, TimeUnit.SECONDS);
                    assertEquals("PROCESSING", jdbcTemplate.queryForObject("""
                            SELECT status FROM t_sys_monitor_alert_notification WHERE id=? AND attempt_count=2
                            """, String.class, notificationId));
                    return 200L;
                });
                var next = new MonitorAlertNotifier(jdbcTemplate, nextSender, new MonitorMetricValueFormatter());
                next.dispatch();
                next.dispatchOne(notificationId, 1);
                verify(nextSender).enqueue(any());
                assertEquals(200L, jdbcTemplate.queryForObject("""
                        SELECT email_task_id FROM t_sys_monitor_alert_notification
                        WHERE id=? AND status='SUCCESS' AND attempt_count=2
                        """, Long.class, notificationId));
            } finally {
                resume.countDown();
            }
        }
    }

    @Test
    void existingEqualThresholdStaysFiringUntilMetricDrops() {
        var state = new MonitorAlertStateTxService(jdbcTemplate);
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var threshold = new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, BigDecimal.ONE,
                    BigDecimal.ONE, true, 0, BigDecimal.ONE, 1800, version(ruleId), "持续异常");
            state.evaluate(threshold);
            state.evaluate(threshold);
            state.evaluate(threshold);
            String current = "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?";
            assertEquals("FIRING", jdbcTemplate.queryForObject(current, String.class, SCOPE_ID));
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, BigDecimal.ZERO,
                    BigDecimal.ONE, false, 0, BigDecimal.ONE, 1800, version(ruleId), "恢复正常"));
            assertEquals("RECOVERED", jdbcTemplate.queryForObject(current, String.class, SCOPE_ID));
        });
    }

    @Test
    void concurrentFirstFiringCreatesOneActiveIncidentAndOneNotification() throws Exception {
        jdbcTemplate.update("UPDATE t_sys_monitor_alert_rule SET email_enabled=true WHERE id=?", ruleId);
        MonitorAlertEvaluation evaluation = new MonitorAlertEvaluation(
                ruleId,
                "HOST_CPU_HIGH",
                "HOST",
                SCOPE_ID,
                BigDecimal.valueOf(.95),
                BigDecimal.valueOf(.9),
                true,
                0,
                BigDecimal.valueOf(.8),
                1800,
                version(ruleId),
                "并发告警");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> evaluateAfterBarrier(evaluation, ready, start));
            var second = executor.submit(() -> evaluateAfterBarrier(evaluation, ready, start));
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_id=? AND"
                                + " status IN ('PENDING','FIRING')",
                        Integer.class,
                        ruleId,
                        SCOPE_ID));
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_notification notification JOIN"
                                + " t_sys_monitor_alert_incident incident ON incident.id=notification.incident_id"
                                + " WHERE incident.rule_id=? AND incident.scope_id=? AND"
                                + " notification.notification_type='FIRING'",
                        Integer.class,
                        ruleId,
                        SCOPE_ID));
    }

    @Test
    void closedRetirementCycleStaysClosedAndNextFaultCreatesNewCycle() {
        long instanceRuleId = jdbcTemplate.queryForObject(
                "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='INSTANCE_HEAP_HIGH'",
                Long.class);
        jdbcTemplate.update(
                """
INSERT INTO t_sys_monitor_instance
(id,instance_id,host_id,application_name,first_seen_time,last_seen_time,last_start_time,lifecycle)
VALUES(-9100002,?,?,?,now(),now(),now(),'ACTIVE')
""",
                SCOPE_ID,
                "verify-host",
                "verify-app");
        jdbcTemplate.update(
                """
        INSERT INTO t_sys_monitor_alert_incident
        (id,rule_id,rule_code,scope_type,scope_id,status,cycle_key,started_at,last_evaluated_at,
         last_value,peak_value,threshold,notification_count,summary,version,close_reason)
        VALUES(-9100001,?,'INSTANCE_HEAP_HIGH','INSTANCE',?,'CLOSED','retired-cycle',now(),now(),
               .95,.95,.9,0,'已退役','0','INSTANCE_RETIRED')
        """,
                instanceRuleId,
                SCOPE_ID);
        MonitorAlertEvaluation nextFault = new MonitorAlertEvaluation(
                instanceRuleId,
                "INSTANCE_HEAP_HIGH",
                "INSTANCE",
                SCOPE_ID,
                BigDecimal.valueOf(.96),
                BigDecimal.valueOf(.9),
                true,
                0,
                BigDecimal.valueOf(.8),
                1800,
                version(instanceRuleId),
                "重新激活后的新异常");

        transactionTemplate.executeWithoutResult(
                status -> new MonitorAlertStateTxService(jdbcTemplate).evaluate(nextFault));

        assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_id=?",
                        Integer.class,
                        instanceRuleId,
                        SCOPE_ID));
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_id=? AND"
                                + " status='CLOSED' AND close_reason='INSTANCE_RETIRED'",
                        Integer.class,
                        instanceRuleId,
                        SCOPE_ID));
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_id=? AND"
                                + " status='FIRING' AND cycle_key<>'retired-cycle'",
                        Integer.class,
                        instanceRuleId,
                        SCOPE_ID));
    }

    @ParameterizedTest
    @CsvSource({"0.90,60,true", "0.60,60,true", "0.7000004,60,false", "0.70,30,false"})
    void pendingTimerOnlyResetsOnStoredThresholdChange(BigDecimal nextThreshold, int duration, boolean reset) {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var rules = new MonitorAlertTxService(jdbcTemplate);
            var state = new MonitorAlertStateTxService(jdbcTemplate);
            int version = version(ruleId);
            BigDecimal initial = new BigDecimal("0.70");
            rules.saveRule(cpuRule(version, initial, 60), -1L);
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, new BigDecimal("0.75"),
                    initial, true, 60, null, 1800, version + 1, "原阈值"));
            long original = jdbcTemplate.queryForObject("""
                    UPDATE t_sys_monitor_alert_incident SET started_at=LOCALTIMESTAMP-interval '70 seconds'
                    WHERE scope_id=? RETURNING id
                    """, Long.class, SCOPE_ID);

            rules.saveRule(cpuRule(version + 1, nextThreshold, duration), -1L);
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, new BigDecimal("0.95"),
                    nextThreshold, true, duration, null, 1800, version + 2, "当前阈值"));
            String active = " FROM t_sys_monitor_alert_incident WHERE scope_id=? AND status IN ('PENDING','FIRING')";
            assertEquals(reset ? "PENDING" : "FIRING", jdbcTemplate.queryForObject("SELECT status" + active, String.class, SCOPE_ID));
            assertEquals(reset, jdbcTemplate.queryForObject("SELECT id<>?" + active, Boolean.class, original, SCOPE_ID));
            assertEquals(nextThreshold.setScale(6, java.math.RoundingMode.HALF_UP), jdbcTemplate.queryForObject("SELECT threshold" + active, BigDecimal.class, SCOPE_ID));
        });
    }

    private MonitorAlertRuleSaveForm cpuRule(int version, BigDecimal threshold, int duration) {
        return new MonitorAlertRuleSaveForm(ruleId, version, true, "WARNING", threshold, duration, null, 1800, false, List.of(), null);
    }

    @Test
    void staleUnavailableMetricCannotInterruptPendingUnderNewRule() {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var state = new MonitorAlertStateTxService(jdbcTemplate);
            int previous = version(ruleId);
            jdbcTemplate.update("UPDATE t_sys_monitor_alert_rule SET version=version+1 WHERE id=?", ruleId);
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, BigDecimal.ONE,
                    BigDecimal.ONE, true, 60, BigDecimal.ZERO, 1800, previous + 1, "新规则异常"));

            state.metricUnavailable(ruleId, previous, "HOST", SCOPE_ID);
            assertEquals("PENDING", jdbcTemplate.queryForObject(
                    "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?", String.class, SCOPE_ID));
            state.metricUnavailable(ruleId, previous + 1, "HOST", SCOPE_ID);
            assertEquals("METRIC_UNAVAILABLE", jdbcTemplate.queryForObject(
                    "SELECT close_reason FROM t_sys_monitor_alert_incident WHERE scope_id=? AND status='CLOSED'", String.class, SCOPE_ID));
        });
    }

    @Test
    void disableWinsAgainstAnEvaluationWaitingOnTheRuleLock() throws Exception {
        MonitorAlertEvaluation evaluation = new MonitorAlertEvaluation(
                ruleId,
                "HOST_CPU_HIGH",
                "HOST",
                SCOPE_ID,
                BigDecimal.valueOf(.95),
                BigDecimal.valueOf(.9),
                true,
                0,
                BigDecimal.valueOf(.8),
                1800,
                version(ruleId),
                "停用并发");
        CountDownLatch disabledButUncommitted = new CountDownLatch(1);
        CountDownLatch evaluationStarted = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var disable = executor.submit(
                    () -> transactionTemplate.executeWithoutResult(
                            status -> {
                                jdbcTemplate.update(
                                        "UPDATE t_sys_monitor_alert_rule SET enabled=false WHERE id=?", ruleId);
                                disabledButUncommitted.countDown();
                                await(allowCommit);
                            }));
            disabledButUncommitted.await(5, TimeUnit.SECONDS);
            var evaluate = executor.submit(
                    () -> {
                        evaluationStarted.countDown();
                        transactionTemplate.executeWithoutResult(
                                status -> new MonitorAlertStateTxService(jdbcTemplate).evaluate(evaluation));
                    });
            evaluationStarted.await(5, TimeUnit.SECONDS);
            allowCommit.countDown();
            disable.get(10, TimeUnit.SECONDS);
            evaluate.get(10, TimeUnit.SECONDS);
        }
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_id=? AND"
                                + " status IN ('PENDING','FIRING')",
                        Integer.class,
                        ruleId,
                        SCOPE_ID));
    }

    @Test
    void retirementWinsAgainstOfflineEvaluationWaitingOnTheInstanceLock() throws Exception {
        long offlineRuleId = jdbcTemplate.queryForObject(
                "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='INSTANCE_OFFLINE'",
                Long.class);
        jdbcTemplate.update(
                """
INSERT INTO t_sys_monitor_instance
(id,instance_id,host_id,application_name,first_seen_time,last_seen_time,last_start_time,lifecycle)
VALUES(-9200001,?,?,?,now(),now(),now(),'ACTIVE')
""",
                SCOPE_ID,
                "verify-host",
                "verify-app");
        MonitorAlertEvaluation evaluation = new MonitorAlertEvaluation(
                offlineRuleId,
                "INSTANCE_OFFLINE",
                "INSTANCE",
                SCOPE_ID,
                BigDecimal.ONE,
                BigDecimal.ONE,
                true,
                0,
                BigDecimal.ZERO,
                1800,
                version(offlineRuleId),
                "退役并发");
        CountDownLatch retiredButUncommitted = new CountDownLatch(1);
        CountDownLatch evaluationStarted = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var retire = executor.submit(
                    () -> transactionTemplate.executeWithoutResult(
                            status -> {
                                jdbcTemplate.update(
                                        "UPDATE t_sys_monitor_instance SET lifecycle='RETIRED',retired_at=now()"
                                                + " WHERE instance_id=?",
                                        SCOPE_ID);
                                retiredButUncommitted.countDown();
                                await(allowCommit);
                            }));
            retiredButUncommitted.await(5, TimeUnit.SECONDS);
            var evaluate = executor.submit(
                    () -> {
                        evaluationStarted.countDown();
                        transactionTemplate.executeWithoutResult(
                                status -> new MonitorAlertStateTxService(jdbcTemplate).evaluate(evaluation));
                    });
            evaluationStarted.await(5, TimeUnit.SECONDS);
            allowCommit.countDown();
            retire.get(10, TimeUnit.SECONDS);
            evaluate.get(10, TimeUnit.SECONDS);
        }
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_id=? AND"
                                + " status IN ('PENDING','FIRING')",
                        Integer.class,
                        offlineRuleId,
                        SCOPE_ID));
    }

    private void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private void evaluateAfterBarrier(
            MonitorAlertEvaluation evaluation, CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            start.await(5, TimeUnit.SECONDS);
            transactionTemplate.executeWithoutResult(
                    status -> new MonitorAlertStateTxService(jdbcTemplate).evaluate(evaluation));
        } catch (DuplicateKeyException ignored) {
            // 另一事务已经赢得 active incident 唯一约束，等价于生产 evaluator 的收敛策略。
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
