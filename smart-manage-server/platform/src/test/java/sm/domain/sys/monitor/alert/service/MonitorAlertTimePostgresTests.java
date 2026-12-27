package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertIncidentListForm;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertNotificationListForm;
import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.home.service.MonitorOverviewService;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService;
import sm.domain.sys.monitor.runtime.service.MonitorTopologyService;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 保护告警读回无偏移时间、持续时间判断与邮件重试调度。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MonitorAlertTimePostgresTests {
    @Test
    void defaultPartitionRowsFireAndRecoverOneDatabaseIncident() {
        var dataSource = new DriverManagerDataSource(
                System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"),
                System.getProperty("smartManage.testDbPassword"));
        var jdbc = new JdbcTemplate(dataSource);
        new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            var formatter = new MonitorMetricValueFormatter();
            var alerts = new MonitorAlertService(jdbc, null, new MonitorAlertStateTxService(jdbc), null, formatter);
            var evaluator = new MonitorAlertEvaluator(new MonitorProperties(), jdbc, mock(MonitorSnapshotService.class),
                    mock(MonitorInstanceRegistry.class), mock(MonitorTopologyService.class), alerts, formatter);
            // 使用数据库当前时间，确保测试机早于种子数据时间时规则也能生效。
            jdbc.update("UPDATE t_sys_monitor_alert_rule SET update_time=statement_timestamp() WHERE rule_code='PARTITION_UNHEALTHY'");
            jdbc.update("""
                    INSERT INTO t_sys_login_log(id,event_type,create_time)
                    VALUES(-9300800,'LOGIN_SUCCESS',TIMESTAMP '1900-01-01')
                    """);
            evaluator.evaluatePartitions();
            evaluator.evaluatePartitions();
            String incidentQuery = """
                    SELECT status,summary FROM t_sys_monitor_alert_incident
                    WHERE rule_code='PARTITION_UNHEALTHY' AND scope_type='DATABASE' AND scope_id='PostgreSQL'
                    """;
            var incident = jdbc.queryForMap(incidentQuery);
            assertEquals("FIRING", incident.get("status"));
            assertTrue(incident.get("summary").toString().contains("t_sys_login_log"));
            jdbc.update("DELETE FROM t_sys_login_log_default WHERE id=-9300800");
            evaluator.evaluatePartitions();
            var recovered = jdbc.queryForMap(incidentQuery);
            assertEquals("RECOVERED", recovered.get("status"));
            assertTrue(recovered.get("summary").toString().contains("t_sys_login_log"));
        });
    }

    @Test
    void evaluatesAndRetriesUsingBeijingLocalTime() {
        var dataSource = new DriverManagerDataSource(
                System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"),
                System.getProperty("smartManage.testDbPassword"));
        var jdbc = new JdbcTemplate(dataSource);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long ruleId = jdbc.queryForObject(
                    "SELECT id FROM t_sys_monitor_alert_rule WHERE rule_code='HOST_CPU_HIGH'", Long.class);
            int version = jdbc.queryForObject("UPDATE t_sys_monitor_alert_rule SET email_enabled=true WHERE id=? RETURNING version", Integer.class, ruleId);
            jdbc.update("""
          INSERT INTO t_sys_monitor_alert_rule_recipient(id,rule_id,user_id,create_time)
          SELECT -9001000,?,id,LOCALTIMESTAMP FROM t_sys_user WHERE username='administrator'
          ON CONFLICT (rule_id,user_id) DO NOTHING
          """, ruleId);
            String hostId = "verify-alert-local-time";
            Instant first = Instant.now().minusSeconds(90);
            var evaluation = new MonitorAlertEvaluation(
                    ruleId, "HOST_CPU_HIGH", "HOST", hostId, BigDecimal.ONE, new BigDecimal("0.9"),
                    first, 60, null, 1800, version, "验证北京时间");
            var state = new MonitorAlertStateTxService(jdbc);
            state.evaluate(evaluation);
            state.evaluate(evaluation);
            // 处理时已经过了 60 秒，但重复的旧样本和未满一分钟的新样本均不足以确认持续异常。
            assertEquals(0, jdbc.queryForObject(
                    "SELECT version FROM t_sys_monitor_alert_incident WHERE scope_id=?", Integer.class, hostId));
            state.evaluate(new MonitorAlertEvaluation(
                    ruleId, "HOST_CPU_HIGH", "HOST", hostId, BigDecimal.ONE, new BigDecimal("0.9"),
                    first.plusSeconds(59), 60, null, 1800, version, "尚未满一分钟"));
            assertEquals("PENDING", jdbc.queryForObject(
                    "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?", String.class, hostId));
            state.evaluate(new MonitorAlertEvaluation(
                    ruleId, "HOST_CPU_HIGH", "HOST", hostId, BigDecimal.ONE, new BigDecimal("0.9"),
                    first.plusSeconds(60), 60, null, 1800, version, "验证北京时间"));
            assertEquals("FIRING", jdbc.queryForObject(
                    "SELECT status FROM t_sys_monitor_alert_incident WHERE scope_id=?", String.class, hostId));

            // 模拟告警事务已经提交，通知对后续分派可见。
            jdbc.update("""
          UPDATE t_sys_monitor_alert_notification SET next_attempt_time=LOCALTIMESTAMP
          WHERE incident_id=(SELECT id FROM t_sys_monitor_alert_incident WHERE scope_id=?)
          """, hostId);
            var emailSender = mock(EmailNotificationSender.class);
            when(emailSender.enqueue(any())).thenThrow(new IllegalStateException("验证重试"));
            new MonitorAlertNotifier(jdbc, emailSender, new MonitorMetricValueFormatter()).dispatch();
            verify(emailSender).enqueue(any());
            // 从首页定位活动事件，精确条件与入队状态都应使用同一条事件。
            var overview = new MonitorOverviewService(mock(MonitorTopologyService.class), mock(MonitorSnapshotService.class), jdbc).overview();
            var item = overview.getCurrentAbnormal().stream().filter(row -> hostId.equals(row.getScopeId())).findFirst().orElseThrow();
            assertEquals("FIRING", item.getStatus());
            var service = new MonitorAlertService(jdbc, null, state, mock(CurrentUserContext.class), new MonitorMetricValueFormatter());
            var filter = new MonitorAlertIncidentListForm();
            filter.setStatus("ACTIVE");
            filter.setRuleCode(item.getRuleCode());
            filter.setScopeId(hostId);
            filter.setIncidentId(item.getId());
            filter.setStartDate(item.getStartedAt().toLocalDate());
            filter.setEndDate(filter.getStartDate());
            assertEquals(1, service.incidents(filter).getTotal());
            filter.setEndDate(filter.getStartDate().minusDays(1));
            filter.setStartDate(null);
            assertEquals(0, service.incidents(filter).getTotal());
            var notificationFilter = new MonitorAlertNotificationListForm();
            notificationFilter.setIncidentId(item.getId());
            var pending = service.notifications(notificationFilter).getRecords().getFirst();
            assertEquals("PENDING", pending.status());
            assertTrue(pending.reason().contains("入队失败"));
            assertNull(pending.emailTaskId());
            assertNull(pending.deliveryStatus());
            assertEquals("PENDING", jdbc.queryForObject("""
          SELECT notification.status FROM t_sys_monitor_alert_notification notification
          JOIN t_sys_monitor_alert_incident incident ON incident.id=notification.incident_id
          WHERE incident.scope_id=?
          """, String.class, hostId));
            var expected = jdbc.queryForObject(
                    "SELECT LOCALTIMESTAMP + interval '5 minutes'", LocalDateTime.class);
            assertEquals(expected, jdbc.queryForObject("""
          SELECT notification.next_attempt_time FROM t_sys_monitor_alert_notification notification
          JOIN t_sys_monitor_alert_incident incident ON incident.id=notification.incident_id
          WHERE incident.scope_id=?
          """, LocalDateTime.class, hostId));
            // 模拟重试前规则已关闭，投递器仍需独立复查，不能仅依赖保存事务的跳过标记。
            jdbc.update("UPDATE t_sys_monitor_alert_rule SET email_enabled=false WHERE id=?", ruleId);
            jdbc.update("UPDATE t_sys_monitor_alert_notification SET next_attempt_time=LOCALTIMESTAMP WHERE status='PENDING'");
            new MonitorAlertNotifier(jdbc, emailSender, new MonitorMetricValueFormatter()).dispatch();
            verify(emailSender).enqueue(any());
            assertEquals("SKIPPED", jdbc.queryForObject("""
                    SELECT notification.status FROM t_sys_monitor_alert_notification notification
                    JOIN t_sys_monitor_alert_incident incident ON incident.id=notification.incident_id
                    WHERE incident.scope_id=?
                    """, String.class, hostId));
        });
    }
}
