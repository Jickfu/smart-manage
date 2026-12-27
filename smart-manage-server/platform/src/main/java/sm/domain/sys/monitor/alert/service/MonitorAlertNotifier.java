package sm.domain.sys.monitor.alert.service;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import sm.domain.sys.message.email.contract.EmailNotificationCommand;
import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 告警事务只写发件箱；本组件提交事务后再幂等创建邮件任务。 */
@Component
@RequiredArgsConstructor
@Slf4j
class MonitorAlertNotifier {
    private final JdbcTemplate jdbcTemplate;
    private final EmailNotificationSender emailSender;
    private final MonitorMetricValueFormatter valueFormatter;

    @Scheduled(fixedDelayString = "${smart-manage.domain.sys.monitor.alert.notification-interval-ms}")
    void dispatch() {
        recoverClaims();
        for (Claim claim : claim(20)) {
            dispatchOne(claim.id(), claim.attemptCount());
        }
    }

    private record Claim(long id, int attemptCount) {
    }

    private List<Claim> claim(int limit) {
        return jdbcTemplate.query(
                """
UPDATE t_sys_monitor_alert_notification SET status='PROCESSING',claimed_time=LOCALTIMESTAMP,attempt_count=attempt_count+1
WHERE id IN (SELECT id FROM t_sys_monitor_alert_notification WHERE status='PENDING' AND next_attempt_time<=LOCALTIMESTAMP
ORDER BY id FOR UPDATE SKIP LOCKED LIMIT ?) RETURNING id,attempt_count
""",
                (row, index) -> new Claim(row.getLong("id"), row.getInt("attempt_count")),
                limit);
    }

    void dispatchOne(long notificationId, int attemptCount) {
        try {
            Map<String, Object> notification = jdbcTemplate.queryForMap(
                    """
SELECT a.*,b.rule_code,b.scope_type,b.scope_id,b.status incident_status,b.summary,b.started_at,b.fired_at,
b.recovered_at,b.last_value,b.peak_value,c.name rule_name,c.severity,c.value_kind,c.display_unit
FROM t_sys_monitor_alert_notification a JOIN t_sys_monitor_alert_incident b ON b.id=a.incident_id
JOIN t_sys_monitor_alert_rule c ON c.id=b.rule_id WHERE a.id=?
""",
                    notificationId);
            String type = (String) notification.get("notification_type");
            String incidentStatus = (String) notification.get("incident_status");
            // 领取超时后可能已被其他节点重领，旧发送者不得覆盖新一轮结果。
            if (!"PROCESSING".equals(notification.get("status"))
                    || ((Number) notification.get("attempt_count")).intValue() != attemptCount) {
                return;
            }
            boolean dispatchable = "RECOVERY".equals(type)
                    ? "RECOVERED".equals(incidentStatus)
                    : "FIRING".equals(incidentStatus);
            if (!dispatchable) {
                markSkipped(notificationId, attemptCount, "告警事件状态已不允许发送该通知");
                return;
            }
            List<Long> recipients = jdbcTemplate.queryForList(
                    """
              SELECT user_id FROM t_sys_monitor_alert_rule_recipient WHERE rule_id=(
              SELECT rule_id FROM t_sys_monitor_alert_incident WHERE id=?) ORDER BY user_id
              """,
                    Long.class,
                    ((Number) notification.get("incident_id")).longValue());
            if (recipients.isEmpty()) {
                markSkipped(notificationId, attemptCount, "告警规则未配置邮件接收人");
                return;
            }
            String lastValue = formatted(notification, "last_value");
            String peakValue = formatted(notification, "peak_value");
            String subject = "[Smart Manage]["
                    + notification.get("severity")
                    + "] "
                    + ("RECOVERY".equals(type) ? "已恢复：" : "告警：")
                    + notification.get("rule_name");
            String text = notification.get("summary")
                    + "\n对象："
                    + notification.get("scope_type")
                    + "/"
                    + notification.get("scope_id")
                    + "\n开始时间："
                    + notification.get("started_at")
                    + "\n当前值："
                    + lastValue
                    + "\n峰值："
                    + peakValue;
            String html = "<p>"
                    + escape((String) notification.get("summary"))
                    + "</p><p>对象："
                    + escape(notification.get("scope_type") + "/" + notification.get("scope_id"))
                    + "</p><p>开始时间："
                    + escape(String.valueOf(notification.get("started_at")))
                    + "</p><p>当前值："
                    + escape(lastValue)
                    + "</p><p>峰值："
                    + escape(peakValue)
                    + "</p>";
            Integer stillDispatchable = jdbcTemplate.queryForObject(
                    """
SELECT count(*) FROM t_sys_monitor_alert_notification notification
JOIN t_sys_monitor_alert_incident incident ON incident.id=notification.incident_id
JOIN t_sys_monitor_alert_rule rule ON rule.id=incident.rule_id
WHERE notification.id=? AND notification.status='PROCESSING' AND notification.attempt_count=?
AND rule.enabled AND rule.email_enabled
AND ((notification.notification_type='RECOVERY' AND incident.status='RECOVERED')
  OR (notification.notification_type IN ('FIRING','REPEAT') AND incident.status='FIRING'))
""",
                    Integer.class,
                    notificationId, attemptCount);
            if (stillDispatchable == null || stillDispatchable != 1) {
                markSkipped(notificationId, attemptCount, "告警规则、邮件开关或事件状态已不允许发送该通知");
                return;
            }
            Long taskId = emailSender.enqueue(
                    new EmailNotificationCommand(
                            "monitor.alert",
                            "monitor.alert:" + notificationId,
                            recipients,
                            subject,
                            html,
                            text));
            jdbcTemplate.update(
                    "UPDATE t_sys_monitor_alert_notification SET"
                            + " status='SUCCESS',email_task_id=?,completed_time=LOCALTIMESTAMP,error_message=NULL WHERE"
                            + " id=? AND status='PROCESSING' AND attempt_count=?",
                    taskId,
                    notificationId, attemptCount);
        } catch (Exception exception) {
            String reason = failureReason(exception);
            boolean exhausted = attemptCount >= 10;
            // 下次尝试时间非空，终态沿用本次到期时间，只有待重试的通知才顺延。
            jdbcTemplate.update(
                    """
                    UPDATE t_sys_monitor_alert_notification SET status=?,completed_time=CASE WHEN ? THEN LOCALTIMESTAMP END,
                    next_attempt_time=CASE WHEN ? THEN next_attempt_time ELSE LOCALTIMESTAMP+interval '5 minutes' END,
                    error_message=?,claimed_time=NULL WHERE id=? AND status='PROCESSING' AND attempt_count=?
                    """,
                    exhausted ? "FAILED" : "PENDING", exhausted, exhausted, reason, notificationId, attemptCount);
            log.warn("监控告警邮件入队失败: notificationId={}, attempt={}, reason={}, errorType={}",
                    notificationId, attemptCount, reason, exception.getClass().getName());
        }
    }

    /** 告警使用固定邮件模板，凭错误类别提示排查方向，避免将收件人身份或底层 SQL 写入发件箱和日志。 */
    private String failureReason(Exception exception) {
        if (exception instanceof BizException failure) {
            if (failure.getCode() == ResultEnum.CONFIG_ERROR.getCode()) {
                return "默认发信账号不可用";
            }
            if (failure.getCode() == ResultEnum.PARAM_ERROR.getCode() || failure.getCode() == ResultEnum.NOT_FOUND.getCode()) {
                return "请核对收件用户的状态和邮箱";
            }
        }
        return "邮件入队失败";
    }

    private String formatted(Map<String, Object> notification, String column) {
        Object raw = notification.get(column);
        java.math.BigDecimal value = raw == null
                ? null
                : raw instanceof java.math.BigDecimal decimal
                        ? decimal
                        : new java.math.BigDecimal(raw.toString());
        return valueFormatter.format(
                value, (String) notification.get("value_kind"), (String) notification.get("display_unit"));
    }

    private void recoverClaims() {
        jdbcTemplate.update(
                """
UPDATE t_sys_monitor_alert_notification SET status='PENDING',claimed_time=NULL,next_attempt_time=LOCALTIMESTAMP
WHERE status='PROCESSING' AND claimed_time<LOCALTIMESTAMP-interval '5 minutes'
""");
    }

    private void markSkipped(long id, int attemptCount, String reason) {
        jdbcTemplate.update(
                "UPDATE t_sys_monitor_alert_notification SET"
                        + " status='SKIPPED',completed_time=LOCALTIMESTAMP,error_message=? WHERE id=?"
                        + " AND status='PROCESSING' AND attempt_count=?",
                reason,
                id, attemptCount);
    }

    private String escape(String value) {
        return value == null
                ? ""
                : value
                        .replace("&", "&amp;")
                        .replace("<", "&lt;")
                        .replace(">", "&gt;")
                        .replace("\"", "&quot;");
    }
}
