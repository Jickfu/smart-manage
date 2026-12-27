package sm.domain.sys.monitor.alert.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import sm.domain.sys.message.email.constant.EmailPermission;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertIncidentListForm;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertNotificationListForm;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertIncidentVO;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertNotificationVO;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertRuleVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;

@Service
@RequiredArgsConstructor
public class MonitorAlertService {
    private final JdbcTemplate jdbcTemplate;
    private final MonitorAlertTxService txService;
    private final MonitorAlertStateTxService stateTxService;
    private final CurrentUserContext currentUserContext;
    private final MonitorMetricValueFormatter valueFormatter;

    public List<MonitorAlertRuleVO> rules() {
        List<MonitorAlertRuleVO> rules = jdbcTemplate.query(
                "SELECT * FROM t_sys_monitor_alert_rule ORDER BY id",
                (rs, row) -> new MonitorAlertRuleVO(
                        rs.getLong("id"),
                        rs.getString("rule_code"),
                        rs.getString("name"),
                        rs.getString("scope_type"),
                        rs.getBoolean("enabled"),
                        rs.getString("severity"),
                        rs.getBigDecimal("threshold"),
                        rs.getInt("duration_seconds"),
                        rs.getBigDecimal("recovery_threshold"),
                        rs.getInt("repeat_interval_seconds"),
                        rs.getBoolean("email_enabled"),
                        rs.getString("description"),
                        rs.getInt("version"),
                        rs.getString("value_kind"),
                        rs.getString("display_unit"),
                        rs.getBigDecimal("min_value"),
                        rs.getBigDecimal("max_value"),
                        rs.getBigDecimal("recommended_threshold"),
                        new ArrayList<>()));
        if (rules.isEmpty()) {
            return rules;
        }
        Map<Long, List<MonitorAlertRuleVO.UserRef>> recipients = new HashMap<>();
        for (MonitorAlertRuleVO rule : rules) {
            recipients.put(rule.id(), rule.recipientUsers());
        }
        new NamedParameterJdbcTemplate(jdbcTemplate).query("""
                SELECT a.rule_id,b.id,b.number,b.name FROM t_sys_monitor_alert_rule_recipient a
                JOIN t_sys_user b ON b.id=a.user_id WHERE a.rule_id IN (:ruleIds)
                ORDER BY a.rule_id,b.number,b.id
                """, Map.of("ruleIds", recipients.keySet()), row -> {
            recipients.get(row.getLong("rule_id")).add(new MonitorAlertRuleVO.UserRef(
                    row.getLong("id"), row.getString("number"), row.getString("name")));
        });
        return rules;
    }

    @BizLog("保存监控告警规则")
    @AdministratorOnly
    public void saveRule(MonitorAlertRuleSaveForm form) {
        txService.saveRule(form, currentUserContext.getUserId());
    }

    public PageData<MonitorAlertIncidentVO> incidents(MonitorAlertIncidentListForm form) {
        List<Object> arguments = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (form.getIncidentId() != null) {
            where.append(" AND a.id=?");
            arguments.add(form.getIncidentId());
        }
        if ("ACTIVE".equals(form.getStatus())) {
            where.append(" AND a.status IN ('PENDING','FIRING')");
        } else {
            append(where, arguments, "a.status", form.getStatus());
        }
        append(where, arguments, "a.rule_code", form.getRuleCode());
        append(where, arguments, "a.scope_id", form.getScopeId());
        if (form.getStartDate() != null && form.getEndDate() != null && form.getEndDate().isBefore(form.getStartDate())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "开始日期不能晚于结束日期");
        }
        if (form.getStartDate() != null) {
            where.append(" AND a.started_at >= ?");
            arguments.add(form.getStartDate().atStartOfDay());
        }
        if (form.getEndDate() != null) {
            where.append(" AND a.started_at < CAST(? AS timestamp) + interval '1 day'");
            arguments.add(form.getEndDate().atStartOfDay());
        }
        append(where, arguments, "b.severity", form.getSeverity());
        append(where, arguments, "a.scope_type", form.getScopeType());
        if (StringUtils.hasText(form.getKeyword())) {
            where.append(" AND (a.scope_id ILIKE ? OR a.summary ILIKE ?)");
            String pattern = "%" + ListQueryUtil.escapeLike(form.getKeyword().trim()) + "%";
            arguments.add(pattern);
            arguments.add(pattern);
        }
        Long total = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM t_sys_monitor_alert_incident a JOIN t_sys_monitor_alert_rule b ON"
                        + " b.id=a.rule_id"
                        + where,
                Long.class,
                arguments.toArray());
        arguments.add(form.getPageSize());
        arguments.add((form.getPageNum() - 1) * form.getPageSize());
        List<MonitorAlertIncidentVO> records = jdbcTemplate.query(
                """
SELECT a.*,b.name rule_name,b.severity,b.value_kind,b.display_unit FROM t_sys_monitor_alert_incident a
JOIN t_sys_monitor_alert_rule b ON b.id=a.rule_id
"""
                        + where
                        + " ORDER BY a.started_at DESC,a.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new MonitorAlertIncidentVO(
                        rs.getLong("id"),
                        rs.getString("rule_code"),
                        rs.getString("rule_name"),
                        rs.getString("severity"),
                        rs.getString("scope_type"),
                        rs.getString("scope_id"),
                        rs.getString("status"),
                        rs.getString("close_reason"),
                        rs.getObject("started_at", java.time.LocalDateTime.class),
                        rs.getObject("fired_at", java.time.LocalDateTime.class),
                        rs.getObject("recovered_at", java.time.LocalDateTime.class),
                        rs.getBigDecimal("last_value"),
                        rs.getBigDecimal("peak_value"),
                        valueFormatter.format(
                                rs.getBigDecimal("last_value"),
                                rs.getString("value_kind"),
                                rs.getString("display_unit")),
                        valueFormatter.format(
                                rs.getBigDecimal("peak_value"),
                                rs.getString("value_kind"),
                                rs.getString("display_unit")),
                        rs.getString("summary")),
                arguments.toArray());
        return PageData.of(total == null ? 0 : total, form.getPageNum(), form.getPageSize(), records);
    }

    public PageData<MonitorAlertNotificationVO> notifications(MonitorAlertNotificationListForm form) {
        // 入队和 SMTP 投递是两个阶段。普通告警查看者不读取邮件任务，也不回显底层异常与收件人。
        boolean includeDelivery = currentUserContext.isAdministrator() && StpUtil.hasPermission(EmailPermission.RECORD_DETAIL);
        Long total = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM t_sys_monitor_alert_notification WHERE incident_id=?", Long.class, form.getIncidentId());
        String taskColumns = includeDelivery ? ", b.id AS task_id,b.status AS delivery_status" : "";
        String taskJoin = includeDelivery ? " LEFT JOIN t_sys_email_task b ON b.id=a.email_task_id" : "";
        List<MonitorAlertNotificationVO> records = jdbcTemplate.query("""
                SELECT a.id,a.notification_type,a.status,a.attempt_count,a.create_time,a.next_attempt_time,
                CASE WHEN a.status='SKIPPED' THEN a.error_message
                     WHEN a.error_message LIKE '%收件%' THEN '请核对接收用户的状态和邮箱'
                     WHEN a.error_message LIKE '%账号%' THEN '请核对默认发信账号和启用状态'
                     WHEN a.error_message IS NOT NULL THEN '邮件入队失败，请按通知 ID 核对服务日志' END AS reason
                """ + taskColumns + " FROM t_sys_monitor_alert_notification a" + taskJoin
                + " WHERE a.incident_id=? ORDER BY a.create_time DESC,a.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new MonitorAlertNotificationVO(rs.getLong("id"), rs.getString("notification_type"),
                        rs.getString("status"), rs.getInt("attempt_count"), rs.getObject("create_time", LocalDateTime.class),
                        "PENDING".equals(rs.getString("status")) ? rs.getObject("next_attempt_time", LocalDateTime.class) : null,
                        rs.getString("reason"), includeDelivery ? rs.getObject("task_id", Long.class) : null,
                        includeDelivery ? rs.getString("delivery_status") : null),
                form.getIncidentId(), form.getPageSize(), (form.getPageNum() - 1L) * form.getPageSize());
        return PageData.of(total == null ? 0 : total, form.getPageNum(), form.getPageSize(), records);
    }

    void evaluateInternal(MonitorAlertEvaluation evaluation) {
        stateTxService.evaluate(evaluation);
    }

    private void append(StringBuilder where, List<Object> arguments, String column, String value) {
        if (StringUtils.hasText(value)) {
            where.append(" AND ").append(column).append("=?");
            arguments.add(value.trim());
        }
    }
}
