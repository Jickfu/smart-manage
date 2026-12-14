package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MonitorAlertRecipientsPostgresTests {
    private final PostgresWriteFixture fixture = new PostgresWriteFixture();
    private final MonitorAlertTxService service = new MonitorAlertTxService(fixture.jdbc);

    @Test
    void replacingRecipientsDeduplicatesAndRollsBackRuleAndRecipientsOnInvalidInput() {
        var command = new TransactionTemplate(fixture.transaction.getTransactionManager());
        command.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        // 外层事务隔离测试数据，每次保存用独立保存点检查失败后的版本与接收人。
        fixture.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            fixture.jdbc.update("""
                    INSERT INTO t_sys_user(id,username,name,number,password,enabled,email) VALUES
                    (-93501,'verify-alert-1','接收人一','VERIFY-ALERT-1','',true,'one@example.com'),
                    (-93502,'verify-alert-2','接收人二','VERIFY-ALERT-2','',true,'two@example.com'),
                    (-93503,'verify-alert-3','停用用户','VERIFY-ALERT-3','',false,'three@example.com'),
                    (-93504,'verify-alert-4','邮箱为空','VERIFY-ALERT-4','',true,'  ')
                    """);
            long ruleId = fixture.jdbc.queryForObject(
                    "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='HOST_CPU_HIGH'", Long.class);
            int version = version(ruleId);
            var initial = form(ruleId, version, true, List.of(-93501L, -93502L, -93501L));
            service.saveRule(initial, -93501L);
            assertEquals(List.of(-93502L, -93501L), recipients(ruleId));
            var stale = assertThrows(BizException.class, () -> service.saveRule(initial, -93501L));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), stale.getCode());

            for (List<Long> invalid : List.of(List.of(-93501L, -93503L), List.of(-93501L, -93504L),
                    List.of(-93501L, -93505L), List.<Long>of())) {
                var input = form(ruleId, version + 1, true, invalid);
                var failure = assertThrows(BizException.class, () -> command.executeWithoutResult(
                        nested -> service.saveRule(input, -93501L)));
                assertEquals(ResultEnum.PARAM_ERROR.getCode(), failure.getCode());
                assertEquals(version + 1, version(ruleId));
                assertEquals(List.of(-93502L, -93501L), recipients(ruleId));
            }
            service.saveRule(form(ruleId, version + 1, false, List.of()), -93501L);
            assertEquals(List.of(), recipients(ruleId));
        });
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true"})
    void disablingDeliveryPreservesRecipientsAndRechecksThemWhenReactivated(boolean enabled, boolean emailEnabled) {
        fixture.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            fixture.jdbc.update("""
                    INSERT INTO t_sys_user(id,username,name,number,password,enabled,email) VALUES
                    (-93521,'verify-alert-active','接收人','VERIFY-ALERT-ACTIVE','',true,'recipient@example.invalid')
                    """);
            long ruleId = fixture.jdbc.queryForObject(
                    "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='HOST_CPU_HIGH'", Long.class);
            List<Long> targets = List.of(-93521L);
            int startingVersion = version(ruleId);
            service.saveRule(form(ruleId, startingVersion, true, targets), -93521L);
            fixture.jdbc.update("UPDATE t_sys_user SET enabled=false,email=NULL WHERE id=-93521");

            service.saveRule(form(ruleId, startingVersion + 1, enabled, emailEnabled, targets), -93521L);
            assertEquals(targets, recipients(ruleId));
            var command = new TransactionTemplate(fixture.transaction.getTransactionManager());
            command.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            var restart = form(ruleId, startingVersion + 2, true, targets);
            var failure = assertThrows(BizException.class, () -> command.executeWithoutResult(
                    nested -> service.saveRule(restart, -93521L)));
            assertEquals(ResultEnum.PARAM_ERROR.getCode(), failure.getCode());
            assertEquals(startingVersion + 2, version(ruleId));
            assertEquals(targets, recipients(ruleId));

            fixture.jdbc.update("UPDATE t_sys_user SET enabled=true,email='valid@example.invalid' WHERE id=-93521");
            service.saveRule(restart, -93521L);
            assertEquals(startingVersion + 3, version(ruleId));
        });
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true"})
    void stoppingDeliverySkipsAllUnsentNotificationsAndDiscardsStaleSamples(boolean enabled, boolean emailEnabled) {
        fixture.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            fixture.jdbc.update("""
                    INSERT INTO t_sys_user(id,username,name,number,password,enabled,email) VALUES
                    (-93531,'verify-old','原接收人','VERIFY-ALERT-OLD','',true,'old@example.invalid'),
                    (-93532,'verify-new','新接收人','VERIFY-ALERT-NEW','',true,'new@example.invalid')
                    """);
            long ruleId = fixture.jdbc.queryForObject("SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='HOST_CPU_HIGH'", Long.class);
            int initial = version(ruleId);
            service.saveRule(form(ruleId, initial, true, List.of(-93531L)), -93531L);
            var state = new MonitorAlertStateTxService(fixture.jdbc);
            Instant sampledAt = Instant.now().minusSeconds(2);
            var violation = new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", "verify-delivery", BigDecimal.ONE,
                    BigDecimal.ONE, sampledAt, 0, BigDecimal.ZERO, 1800, initial + 1, "持续故障");
            state.evaluate(violation);
            long incidentId = fixture.jdbc.queryForObject("""
                    UPDATE t_sys_monitor_alert_incident SET last_notified_at=LOCALTIMESTAMP-interval '1 hour'
                    WHERE scope_id='verify-delivery' RETURNING id
                    """, Long.class);
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", "verify-delivery", BigDecimal.ONE,
                    BigDecimal.ONE, sampledAt.plusSeconds(1), 0, BigDecimal.ZERO, 1800, initial + 1, "重复故障"));
            state.evaluate(new MonitorAlertEvaluation(ruleId, "HOST_CPU_HIGH", "HOST", "verify-delivery", BigDecimal.ZERO,
                    BigDecimal.ONE, sampledAt.plusSeconds(2), 0, BigDecimal.ZERO, 1800, initial + 1, "已恢复"));
            // 恢复邮件已被领取，旧投递器在管理员关闭并重新启用后才继续执行。
            long claimed = fixture.jdbc.queryForObject("""
                    UPDATE t_sys_monitor_alert_notification SET status='PROCESSING',attempt_count=1,claimed_time=LOCALTIMESTAMP
                    WHERE incident_id=? AND notification_type='RECOVERY' RETURNING id
                    """, Long.class, incidentId);
            service.saveRule(form(ruleId, initial + 1, enabled, emailEnabled, List.of(-93532L)), -93531L);
            service.saveRule(form(ruleId, initial + 2, true, List.of(-93532L)), -93531L);
            state.evaluate(violation);
            assertEquals(1, fixture.jdbc.queryForObject(
                    "SELECT count(*) FROM t_sys_monitor_alert_incident WHERE scope_id='verify-delivery'", Integer.class));
            var sender = mock(EmailNotificationSender.class);
            var notifier = new MonitorAlertNotifier(fixture.jdbc, sender, new MonitorMetricValueFormatter());
            notifier.dispatchOne(claimed, 1);
            notifier.dispatch();
            verifyNoInteractions(sender);
            assertEquals(List.of("FIRING", "RECOVERY", "REPEAT"), fixture.jdbc.queryForList("""
                    SELECT notification_type FROM t_sys_monitor_alert_notification
                    WHERE incident_id=? AND status='SKIPPED' ORDER BY notification_type
                    """, String.class, incidentId));
        });
    }

    private MonitorAlertRuleSaveForm form(long ruleId, int version, boolean emailEnabled, List<Long> recipients) {
        return form(ruleId, version, true, emailEnabled, recipients);
    }

    private MonitorAlertRuleSaveForm form(long ruleId, int version, boolean enabled, boolean emailEnabled, List<Long> recipients) {
        return new MonitorAlertRuleSaveForm(ruleId, version, enabled, "WARNING", new BigDecimal("0.9"), 60,
                new BigDecimal("0.8"), 1800, emailEnabled, recipients, null);
    }

    private int version(long ruleId) {
        return fixture.jdbc.queryForObject("SELECT version FROM t_sys_monitor_alert_rule WHERE id=?", Integer.class, ruleId);
    }

    private List<Long> recipients(long ruleId) {
        return fixture.jdbc.queryForList("SELECT user_id FROM t_sys_monitor_alert_rule_recipient WHERE rule_id=? ORDER BY user_id",
                Long.class, ruleId);
    }
}
