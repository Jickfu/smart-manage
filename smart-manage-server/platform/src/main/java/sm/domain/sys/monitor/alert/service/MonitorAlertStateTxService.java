package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.system.time.BusinessTime;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class MonitorAlertStateTxService {
    private final JdbcTemplate jdbcTemplate;

    void evaluate(MonitorAlertEvaluation evaluation) {
        List<Boolean> delivery = jdbcTemplate.queryForList(
                "SELECT email_enabled FROM t_sys_monitor_alert_rule WHERE id=? AND version=? AND enabled FOR SHARE",
                Boolean.class, evaluation.ruleId(), evaluation.ruleVersion());
        if (delivery.isEmpty() || !activeScope(evaluation)) {
            return;
        }
        LocalDateTime sampledAt = LocalDateTime.ofInstant(evaluation.sampledAt(), BusinessTime.ZONE).truncatedTo(ChronoUnit.MICROS);
        // 规则固定作用域类型。即使尚未告警或事件已恢复，也要记住已处理时间，防止旧值重新触发。
        int accepted = jdbcTemplate.update("""
                INSERT INTO t_sys_monitor_alert_observation AS current_sample(rule_id,scope_id,sampled_at)
                VALUES (?,?,?)
                ON CONFLICT (rule_id,scope_id) DO UPDATE SET sampled_at=EXCLUDED.sampled_at
                WHERE current_sample.sampled_at < EXCLUDED.sampled_at
                """, evaluation.ruleId(), evaluation.scopeId(), sampledAt);
        if (accepted == 0) {
            return;
        }
        if (evaluation.value() == null) {
            metricUnavailable(evaluation);
            return;
        }
        boolean emailEnabled = delivery.getFirst();
        LocalDateTime now = LocalDateTime.now(BusinessTime.ZONE);
        List<Map<String, Object>> active = jdbcTemplate.queryForList(
                """
SELECT * FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_type=? AND scope_id=?
AND status IN ('PENDING','FIRING') FOR UPDATE
""",
                evaluation.ruleId(),
                evaluation.scopeType(),
                evaluation.scopeId());
        if (active.isEmpty()) {
            if (evaluation.violation()) {
                createPending(evaluation, sampledAt, now, emailEnabled);
            }
            return;
        }
        Map<String, Object> incident = active.getFirst();
        long incidentId = ((Number) incident.get("id")).longValue();
        String status = (String) incident.get("status");
        BigDecimal lastValue = evaluation.value();
        BigDecimal peak = max(decimal(incident.get("peak_value")), lastValue);
        if ("PENDING".equals(status) && !evaluation.violation()) {
            jdbcTemplate.update(
                    """
          UPDATE t_sys_monitor_alert_incident SET status='CLOSED',close_reason='PENDING_CLEARED',
          last_evaluated_at=?,last_value=?,peak_value=?,summary=?,version=version+1 WHERE id=?
          """,
                    now,
                    lastValue,
                    peak,
                    evaluation.summary(),
                    incidentId);
            return;
        }
        // 已保存的相等阈值也必须先退出触发区间，避免恒值反复告警、恢复。
        boolean recovered = "FIRING".equals(status) && !evaluation.violation()
                && (evaluation.recoveryThreshold() == null
                        || evaluation.value().compareTo(evaluation.recoveryThreshold()) <= 0);
        if (recovered) {
            jdbcTemplate.update(
                    """
UPDATE t_sys_monitor_alert_incident SET status='RECOVERED',recovered_at=?,last_evaluated_at=?,
last_value=?,peak_value=?,summary=?,version=version+1 WHERE id=?
""",
                    now,
                    now,
                    lastValue,
                    peak,
                    evaluation.summary(),
                    incidentId);
            if (emailEnabled) {
                enqueue(incidentId, "RECOVERY", 1, now);
            }
            return;
        }
        LocalDateTime startedAt = localTime(incident.get("started_at"));
        if ("PENDING".equals(status)
                && !sampledAt.isBefore(startedAt.plusSeconds(evaluation.durationSeconds()))) {
            jdbcTemplate.update(
                    """
UPDATE t_sys_monitor_alert_incident SET status='FIRING',fired_at=?,last_evaluated_at=?,last_value=?,
peak_value=?,summary=?,last_notified_at=?,notification_count=?,version=version+1 WHERE id=?
""",
                    now,
                    now,
                    lastValue,
                    peak,
                    evaluation.summary(),
                    emailEnabled ? now : null,
                    emailEnabled ? 1 : 0,
                    incidentId);
            if (emailEnabled) {
                enqueue(incidentId, "FIRING", 1, now);
            }
            return;
        }
        LocalDateTime lastNotifiedAt = localTime(incident.get("last_notified_at"));
        int notificationCount = ((Number) incident.get("notification_count")).intValue();
        boolean repeat = "FIRING".equals(status)
                && emailEnabled
                && (lastNotifiedAt == null
                        || !now.isBefore(lastNotifiedAt.plusSeconds(evaluation.repeatIntervalSeconds())));
        jdbcTemplate.update(
                """
UPDATE t_sys_monitor_alert_incident SET last_evaluated_at=?,last_value=?,peak_value=?,summary=?,
last_notified_at=?,notification_count=?,version=version+1 WHERE id=?
""",
                now,
                lastValue,
                peak,
                evaluation.summary(),
                repeat ? now : lastNotifiedAt,
                repeat ? notificationCount + 1 : notificationCount,
                incidentId);
        if (repeat) {
            enqueue(incidentId, lastNotifiedAt == null ? "FIRING" : "REPEAT", notificationCount + 1, now);
        }
    }

    /** UNKNOWN 打断连续异常，仅关闭 PENDING；FIRING 保持原状且不产生恢复通知。 */
    private void metricUnavailable(MonitorAlertEvaluation evaluation) {
        jdbcTemplate.update(
                """
        UPDATE t_sys_monitor_alert_incident SET status='CLOSED',close_reason='METRIC_UNAVAILABLE',
        last_evaluated_at=LOCALTIMESTAMP,version=version+1
        WHERE rule_id=? AND scope_type=? AND scope_id=? AND status='PENDING'
        """,
                evaluation.ruleId(),
                evaluation.scopeType(),
                evaluation.scopeId());
    }

    /** 与退役命令在同一实例行上加锁，避免创建已退役实例的事件。 */
    private boolean activeScope(MonitorAlertEvaluation evaluation) {
        if (!"INSTANCE".equals(evaluation.scopeType())) {
            return true;
        }
        List<String> lifecycle = jdbcTemplate.queryForList(
                "SELECT lifecycle FROM t_sys_monitor_instance WHERE instance_id=? FOR SHARE",
                String.class,
                evaluation.scopeId());
        return !lifecycle.isEmpty() && "ACTIVE".equals(lifecycle.getFirst());
    }

    private void createPending(MonitorAlertEvaluation evaluation, LocalDateTime sampledAt, LocalDateTime now, boolean emailEnabled) {
        long incidentId = IdWorker.getId();
        String cycleKey = now.toString() + ":" + incidentId;
        jdbcTemplate.update(
                """
INSERT INTO t_sys_monitor_alert_incident(id,rule_id,rule_code,scope_type,scope_id,status,cycle_key,
started_at,last_evaluated_at,last_value,peak_value,threshold,notification_count,summary,version)
VALUES(?,?,?,?,?,'PENDING',?,?,?,?,?,?,0,?,0)
""",
                incidentId,
                evaluation.ruleId(),
                evaluation.ruleCode(),
                evaluation.scopeType(),
                evaluation.scopeId(),
                cycleKey,
                sampledAt,
                now,
                evaluation.value(),
                evaluation.value(),
                evaluation.threshold(),
                evaluation.summary());
        if (evaluation.durationSeconds() == 0) {
            jdbcTemplate.update(
                    """
          UPDATE t_sys_monitor_alert_incident SET status='FIRING',fired_at=?,last_notified_at=?,
          notification_count=?,version=version+1 WHERE id=?
          """,
                    now,
                    emailEnabled ? now : null,
                    emailEnabled ? 1 : 0,
                    incidentId);
            if (emailEnabled) {
                enqueue(incidentId, "FIRING", 1, now);
            }
        }
    }

    private void enqueue(long incidentId, String type, int sequence, LocalDateTime now) {
        jdbcTemplate.update(
                """
INSERT INTO t_sys_monitor_alert_notification(id,incident_id,notification_type,sequence_no,status,
attempt_count,next_attempt_time,create_time) VALUES(?,?,?,?,'PENDING',0,?,?)
""",
                IdWorker.getId(),
                incidentId,
                type,
                sequence,
                now,
                now);
    }

    private BigDecimal decimal(Object value) {
        return value instanceof BigDecimal decimal
                ? decimal
                : value == null ? null : new BigDecimal(value.toString());
    }

    private BigDecimal max(BigDecimal first, BigDecimal second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.max(second);
    }

    private LocalDateTime localTime(Object value) {
        // queryForList 将 PostgreSQL 的无偏移 timestamp 读为 JDBC Timestamp。
        return value == null ? null : ((Timestamp) value).toLocalDateTime();
    }
}
