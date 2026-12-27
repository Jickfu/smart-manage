package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.system.time.BusinessTime;

@Service
@Transactional(rollbackFor = Exception.class)
class MonitorAlertStateTxService {
    private final JdbcTemplate jdbcTemplate;
    private final LocalDateTime localProcessStart;

    @Autowired
    MonitorAlertStateTxService(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, MonitorInstanceRegistry.processStartedAt());
    }

    MonitorAlertStateTxService(JdbcTemplate jdbcTemplate, LocalDateTime localProcessStart) {
        this.jdbcTemplate = jdbcTemplate;
        this.localProcessStart = localProcessStart;
    }

    void evaluate(MonitorAlertEvaluation evaluation) {
        List<Boolean> delivery = jdbcTemplate.queryForList(
                "SELECT email_enabled FROM t_sys_monitor_alert_rule WHERE id=? AND version=? AND enabled FOR SHARE",
                Boolean.class, evaluation.ruleId(), evaluation.ruleVersion());
        if (delivery.isEmpty()) {
            return;
        }
        LocalDateTime sampledAt = LocalDateTime.ofInstant(evaluation.sampledAt(), BusinessTime.ZONE).truncatedTo(ChronoUnit.MICROS);
        LocalDateTime processStart = null;
        if ("INSTANCE".equals(evaluation.scopeType())) {
            // 与退役命令锁定同一行。离线规则检查逻辑实例，其他实例指标只属于本次启动的进程。
            // 启动时节点时钟也可能偏快。仍在未来的启动时间不能用来排除校时后的有效采样。
            boolean offlineRule = "INSTANCE_OFFLINE".equals(evaluation.ruleCode());
            // 同名节点已接管时，旧 JVM 恢复后采出的新值也不能写入新进程的事件。
            var starts = jdbcTemplate.queryForList("""
                    SELECT CASE WHEN last_start_time <= statement_timestamp()::timestamp THEN last_start_time END
                    FROM t_sys_monitor_instance WHERE instance_id=? AND lifecycle='ACTIVE'
                    AND (? OR last_start_time=?) FOR SHARE
                    """, LocalDateTime.class, evaluation.scopeId(), offlineRule, localProcessStart);
            if (starts.isEmpty()) {
                return;
            }
            if (!offlineRule) {
                processStart = starts.getFirst();
                if (processStart != null && sampledAt.isBefore(processStart)) {
                    return;
                }
            }
        }
        // 用同一个数据库时刻校验采样和记录本轮评估。未来时间不能阻挡校时后的正常样本。
        var accepted = jdbcTemplate.queryForList("""
                INSERT INTO t_sys_monitor_alert_observation AS current_sample(rule_id,scope_id,sampled_at)
                SELECT ?,?,? WHERE ? <= statement_timestamp()::timestamp
                ON CONFLICT (rule_id,scope_id) DO UPDATE SET sampled_at=EXCLUDED.sampled_at
                WHERE current_sample.sampled_at < EXCLUDED.sampled_at
                RETURNING statement_timestamp()::timestamp
                """, LocalDateTime.class, evaluation.ruleId(), evaluation.scopeId(), sampledAt, sampledAt);
        if (accepted.isEmpty()) {
            return;
        }
        if (evaluation.value() == null) {
            metricUnavailable(evaluation);
            return;
        }
        boolean emailEnabled = delivery.getFirst();
        LocalDateTime now = accepted.getFirst();
        List<Map<String, Object>> active = jdbcTemplate.queryForList(
                """
SELECT * FROM t_sys_monitor_alert_incident WHERE rule_id=? AND scope_type=? AND scope_id=?
AND status IN ('PENDING','FIRING') FOR UPDATE
""",
                evaluation.ruleId(),
                evaluation.scopeType(),
                evaluation.scopeId());
        // JVM 重启打断旧进程的连续异常。已触发的事件仍由新进程的样本按原恢复条件判断。
        if (processStart != null && !active.isEmpty() && "PENDING".equals(active.getFirst().get("status"))
                && localTime(active.getFirst().get("started_at")).isBefore(processStart)) {
            metricUnavailable(evaluation);
            active = List.of();
        }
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
        // 分区告警只有一个数据库维度，恢复后保留上次异常的表名、月份和原因，便于核对故障。
        String closingSummary = "PARTITION_UNHEALTHY".equals(evaluation.ruleCode())
                ? "已恢复，原异常记录为 " + incident.get("summary")
                : evaluation.summary();
        if ("PENDING".equals(status) && !evaluation.violation()) {
            jdbcTemplate.update(
                    """
          UPDATE t_sys_monitor_alert_incident SET status='CLOSED',close_reason='PENDING_CLEARED',
          last_evaluated_at=?,last_value=?,peak_value=?,summary=?,version=version+1 WHERE id=?
          """,
                    now,
                    lastValue,
                    peak,
                    closingSummary,
                    incidentId);
            return;
        }
        boolean recovered = "FIRING".equals(status) && (evaluation.recoveryThreshold() == null
                ? !evaluation.violation()
                : evaluation.value().compareTo(evaluation.recoveryThreshold()) <= 0);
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
                    closingSummary,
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
