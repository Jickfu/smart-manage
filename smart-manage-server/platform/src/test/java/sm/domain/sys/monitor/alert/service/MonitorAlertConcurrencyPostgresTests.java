package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;
import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.domain.sys.monitor.common.model.vo.MonitorInstanceVO;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService;
import sm.domain.sys.monitor.runtime.service.MonitorTopologyService;
import sm.system.time.BusinessTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用 PostgreSQL 验证并发采样、规则变更与事件状态。 */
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
        jdbcTemplate.update("DELETE FROM t_sys_monitor_alert_observation WHERE scope_id=?", SCOPE_ID);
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
                BigDecimal.ONE, Instant.now(), 0, BigDecimal.ZERO, 1800, version(ruleId), "验证超时重领");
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
    void ruleTakesEffectAtDatabaseUpdateTime() {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 只改变本事务的会话时区，让数据库本地时间与 JVM 的北京时间有确定的差距。
            jdbcTemplate.execute("SET LOCAL TIME ZONE 'UTC'");
            new MonitorAlertTxService(jdbcTemplate).saveRule(cpuRule(version(ruleId), new BigDecimal("0.70"), 60), -1L);
            assertTrue(jdbcTemplate.queryForObject("""
                    SELECT update_time BETWEEN transaction_timestamp()::timestamp AND statement_timestamp()::timestamp
                    FROM t_sys_monitor_alert_rule WHERE id=?
                    """, Boolean.class, ruleId));
        });
    }

    @Test
    void firingWithoutRecoveryThresholdContinuesUntilMetricDropsBelowTrigger() {
        var state = new MonitorAlertStateTxService(jdbcTemplate);
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Instant first = Instant.now().minusSeconds(3);
            for (int offset = 0; offset < 3; offset++) {
                state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, BigDecimal.ONE,
                        BigDecimal.ONE, first.plusSeconds(offset), 0, null, 1800, version(ruleId), "持续异常"));
            }
            String current = "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?";
            assertEquals("FIRING", jdbcTemplate.queryForObject(current, String.class, SCOPE_ID));
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, BigDecimal.ZERO,
                    BigDecimal.ONE, first.plusSeconds(3), 0, null, 1800, version(ruleId), "恢复正常"));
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
                Instant.now(),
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

    @ParameterizedTest
    @ValueSource(longs = {-1, 300})
    void closedRetirementCycleStaysClosedAndNextFaultCreatesNewCycle(long startOffsetSeconds) {
        long instanceRuleId = jdbcTemplate.queryForObject(
                "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='INSTANCE_HEAP_HIGH'",
                Long.class);
        // 同时覆盖注册时节点快五分钟、开始采样前已校时的情况。
        Instant startedAt = Instant.now().plusSeconds(startOffsetSeconds);
        registerInstance(startedAt);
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
                Instant.now(),
                0,
                BigDecimal.valueOf(.8),
                1800,
                version(instanceRuleId),
                "重新激活后的新异常");

        transactionTemplate.executeWithoutResult(
                status -> new MonitorAlertStateTxService(jdbcTemplate, LocalDateTime.ofInstant(startedAt, BusinessTime.ZONE)).evaluate(nextFault));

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
            Instant first = Instant.now().minusSeconds(70);
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, new BigDecimal("0.75"),
                    initial, first, 60, null, 1800, version + 1, "原阈值"));
            long original = jdbcTemplate.queryForObject(
                    "SELECT id FROM t_sys_monitor_alert_incident WHERE scope_id=?", Long.class, SCOPE_ID);

            rules.saveRule(cpuRule(version + 1, nextThreshold, duration), -1L);
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, new BigDecimal("0.95"),
                    nextThreshold, first.plusSeconds(70), duration, null, 1800, version + 2, "当前阈值"));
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
            Instant first = Instant.now().minusSeconds(3);
            state.evaluate(cpuSample(previous + 1, first, BigDecimal.ONE, 60));
            state.evaluate(cpuSample(previous, first.plusSeconds(2), null, 60));
            state.evaluate(cpuSample(previous + 1, first.minusSeconds(1), null, 60));
            assertEquals("PENDING", jdbcTemplate.queryForObject(
                    "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?", String.class, SCOPE_ID));
            state.evaluate(cpuSample(previous + 1, first.plusSeconds(1), null, 60));
            assertEquals("METRIC_UNAVAILABLE", jdbcTemplate.queryForObject(
                    "SELECT close_reason FROM t_sys_monitor_alert_incident WHERE scope_id=? AND status='CLOSED'", String.class, SCOPE_ID));
        });
    }

    private MonitorAlertEvaluation cpuSample(int version, Instant sampledAt, BigDecimal value, int duration) {
        return new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", SCOPE_ID, value,
                BigDecimal.ONE, sampledAt, duration, BigDecimal.ZERO, 1800, version, "CPU 采样");
    }

    @Test
    void futureSampleCannotBlockNormalSamplesAfterClockCorrection() {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var state = new MonitorAlertStateTxService(jdbcTemplate);
            int version = version(ruleId);
            Instant now = Instant.now();
            state.evaluate(cpuSample(version, now.plusSeconds(300), BigDecimal.ZERO, 0));
            state.evaluate(cpuSample(version, now, BigDecimal.ONE, 0));
            state.evaluate(cpuSample(version, now.plusSeconds(301), BigDecimal.ZERO, 0));
            assertEquals(List.of("FIRING"), jdbcTemplate.queryForList(
                    "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?", String.class, SCOPE_ID));
        });
    }

    @Test
    void registrationDuringOnlineLookupWaitsForNextOfflineCheck() {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbcTemplate.update("UPDATE t_sys_monitor_alert_rule SET enabled=(rule_code='INSTANCE_OFFLINE'),duration_seconds=0");
            var topology = mock(MonitorTopologyService.class);
            var leader = new MonitorInstanceVO();
            leader.setCurrent(true);
            leader.setInstanceId("online-node");
            jdbcTemplate.update("""
                    INSERT INTO t_sys_monitor_instance
                    (id,instance_id,host_id,application_name,first_seen_time,last_seen_time,last_start_time,lifecycle)
                    VALUES(-9200002,'online-node','verify-host','verify-app',now(),now(),now(),'ACTIVE')
                    """);
            when(topology.onlineInstances()).thenAnswer(call -> {
                // 本轮在线列表已取出，新实例刚刚完成首次登记。
                registerInstance(Instant.now());
                return List.of(leader);
            }).thenReturn(List.of(leader));
            var formatter = new MonitorMetricValueFormatter();
            var alerts = new MonitorAlertService(jdbcTemplate, new MonitorAlertTxService(jdbcTemplate),
                    new MonitorAlertStateTxService(jdbcTemplate), null, formatter);
            var evaluator = new MonitorAlertEvaluator(new MonitorProperties(), jdbcTemplate, mock(MonitorSnapshotService.class),
                    mock(MonitorInstanceRegistry.class), topology, alerts, formatter);
            String events = "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?";
            evaluator.evaluate();
            assertEquals(List.of(), jdbcTemplate.queryForList(events, String.class, SCOPE_ID));
            // 下一轮开始前已登记，且本轮确实离线，此时才允许触发。
            evaluator.evaluate();
            assertEquals(List.of("FIRING"), jdbcTemplate.queryForList(events, String.class, SCOPE_ID));
        });
    }

    @ParameterizedTest
    @CsvSource({"INSTANCE_HEAP_HIGH,60", "INSTANCE_HEAP_HIGH,0", "INSTANCE_OFFLINE,60"})
    void restartOnlyInterruptsPendingProcessMetrics(String code, int duration) {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long id = jdbcTemplate.queryForObject("SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code=?", Long.class, code);
            int version = version(id);
            Instant first = Instant.now().minusSeconds(120);
            var state = new MonitorAlertStateTxService(jdbcTemplate, LocalDateTime.ofInstant(first.minusSeconds(60), BusinessTime.ZONE));
            registerInstance(first.minusSeconds(60));
            state.evaluate(new MonitorAlertEvaluation(id, code, "INSTANCE", SCOPE_ID, BigDecimal.ONE,
                    BigDecimal.ONE, first, duration, BigDecimal.ZERO, 1800, version, "启动前异常"));
            jdbcTemplate.update("UPDATE t_sys_monitor_instance SET last_start_time=? WHERE instance_id=?",
                    LocalDateTime.ofInstant(first.plusSeconds(90), BusinessTime.ZONE), SCOPE_ID);
            if (code.equals("INSTANCE_HEAP_HIGH")) {
                // 上一进程的迟到样本不能恢复已触发的告警，也不能延长旧计时。
                state.evaluate(new MonitorAlertEvaluation(id, code, "INSTANCE", SCOPE_ID, BigDecimal.ZERO,
                        BigDecimal.ONE, first.plusSeconds(60), duration, BigDecimal.ZERO, 1800, version, "旧进程迟到样本"));
                state.evaluate(new MonitorAlertEvaluation(id, code, "INSTANCE", SCOPE_ID, BigDecimal.ZERO,
                        BigDecimal.ONE, first.plusSeconds(99), duration, BigDecimal.ZERO, 1800, version, "被接管进程的新样本"));
            }
            var next = new MonitorAlertStateTxService(jdbcTemplate, LocalDateTime.ofInstant(first.plusSeconds(90), BusinessTime.ZONE));
            next.evaluate(new MonitorAlertEvaluation(id, code, "INSTANCE", SCOPE_ID, BigDecimal.ONE,
                    BigDecimal.ONE, first.plusSeconds(100), duration, BigDecimal.ZERO, 1800, version, "启动后异常"));
            boolean reset = duration > 0 && code.equals("INSTANCE_HEAP_HIGH");
            assertEquals(reset ? List.of("CLOSED", "PENDING") : List.of("FIRING"), jdbcTemplate.queryForList(
                    "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=? ORDER BY started_at", String.class, SCOPE_ID));
        });
    }

    private void registerInstance(Instant startedAt) {
        jdbcTemplate.update("""
                INSERT INTO t_sys_monitor_instance
                (id,instance_id,host_id,application_name,first_seen_time,last_seen_time,last_start_time,lifecycle)
                VALUES(-9200001,?,'verify-host','verify-app',now(),now(),?,'ACTIVE')
                """, SCOPE_ID, LocalDateTime.ofInstant(startedAt, BusinessTime.ZONE));
    }

    @Test
    void delayedSamplesCannotReverseNewerObservationsEvenWithoutAnActiveIncident() {
        transactionTemplate.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var state = new MonitorAlertStateTxService(jdbcTemplate);
            int version = version(ruleId);
            Instant first = Instant.now().minusSeconds(10);
            String states = "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?";
            state.evaluate(cpuSample(version, first, BigDecimal.ZERO, 0));
            state.evaluate(cpuSample(version, first.minusSeconds(1), BigDecimal.ONE, 0));
            assertEquals(List.of(), jdbcTemplate.queryForList(states, String.class, SCOPE_ID));

            state.evaluate(cpuSample(version, first.plusSeconds(1), BigDecimal.ONE, 0));
            state.evaluate(cpuSample(version, first.plusSeconds(3), null, 0));
            state.evaluate(cpuSample(version, first.plusSeconds(2), BigDecimal.ZERO, 0));
            assertEquals(List.of("FIRING"), jdbcTemplate.queryForList(states, String.class, SCOPE_ID));

            state.evaluate(cpuSample(version, first.plusSeconds(5), BigDecimal.ZERO, 0));
            state.evaluate(cpuSample(version, first.plusSeconds(4), BigDecimal.ONE, 0));
            state.evaluate(cpuSample(version, first.plusSeconds(5), BigDecimal.ONE, 0));
            assertEquals(List.of("RECOVERED"), jdbcTemplate.queryForList(states, String.class, SCOPE_ID));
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
                Instant.now(),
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
        registerInstance(Instant.now().minusSeconds(1));
        MonitorAlertEvaluation evaluation = new MonitorAlertEvaluation(
                offlineRuleId,
                "INSTANCE_OFFLINE",
                "INSTANCE",
                SCOPE_ID,
                BigDecimal.ONE,
                BigDecimal.ONE,
                Instant.now(),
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
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
