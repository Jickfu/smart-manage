package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class MonitorAlertTxService {
    private static final Set<String> SEVERITIES = Set.of("INFO", "WARNING", "CRITICAL");
    private final JdbcTemplate jdbcTemplate;

    void saveRule(MonitorAlertRuleSaveForm form, Long userId) {
        if (!SEVERITIES.contains(form.severity())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "告警严重程度不合法");
        }
        // 等上一轮评估释放共享锁再确定更新时间，避免把等锁期间采集的旧值算在新规则内。
        Map<String, Object> metadata = jdbcTemplate.queryForMap(
                "SELECT threshold,value_kind,min_value,max_value FROM t_sys_monitor_alert_rule WHERE id=? FOR UPDATE",
                form.id());
        validateThreshold(metadata, form);
        // PostgreSQL numeric(20,6) 按六位小数入库，取整后触发区间与恢复区间仍须互斥。
        BigDecimal threshold = form.threshold().setScale(6, RoundingMode.HALF_UP);
        if (form.recoveryThreshold() != null
                && form.recoveryThreshold().setScale(6, RoundingMode.HALF_UP).compareTo(threshold) >= 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "按六位小数保存后，恢复阈值必须低于触发阈值");
        }
        int changed = jdbcTemplate.update(
                """
UPDATE t_sys_monitor_alert_rule SET enabled=?,severity=?,threshold=?,duration_seconds=?,
recovery_threshold=?,repeat_interval_seconds=?,email_enabled=?,description=?,update_time=?,update_user=?,version=version+1
WHERE id=? AND version=?
""",
                form.enabled(),
                form.severity(),
                threshold,
                form.durationSeconds(),
                form.recoveryThreshold(),
                form.repeatIntervalSeconds(),
                form.emailEnabled(),
                trim(form.description()),
                LocalDateTime.now(BusinessTime.ZONE),
                userId,
                form.id(),
                form.version());
        if (changed != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "告警规则不存在或已被其他用户修改");
        }
        if (!form.enabled()) {
            jdbcTemplate.update(
                    """
          UPDATE t_sys_monitor_alert_incident SET status='CLOSED',close_reason='RULE_DISABLED',
          last_evaluated_at=LOCALTIMESTAMP,version=version+1
          WHERE rule_id=? AND status IN ('PENDING','FIRING')
          """,
                    form.id());
        } else if (threshold.compareTo((BigDecimal) metadata.get("threshold")) != 0) {
            // 触发阈值改变后从下一次异常重新计时。只改时长保留起点，已触发事件仍走恢复规则。
            jdbcTemplate.update("""
                    UPDATE t_sys_monitor_alert_incident SET status='CLOSED',close_reason='PENDING_CLEARED',
                    last_evaluated_at=LOCALTIMESTAMP,version=version+1
                    WHERE rule_id=? AND status='PENDING'
                    """, form.id());
        }
        if (!form.enabled() || !form.emailEnabled()) {
            // 已领取但尚未投递的通知也要终止，重新启用时不能把旧事件发给新名单。
            jdbcTemplate.update(
                    """
          UPDATE t_sys_monitor_alert_notification SET status='SKIPPED',completed_time=LOCALTIMESTAMP,
          error_message='告警规则或邮件通知已停用',claimed_time=NULL
          WHERE status IN ('PENDING','PROCESSING')
          AND incident_id IN (SELECT id FROM t_sys_monitor_alert_incident WHERE rule_id=?)
          """,
                    form.id());
        }
        replaceRecipients(form);
    }

    private void replaceRecipients(MonitorAlertRuleSaveForm form) {
        Set<Long> userIds = form.recipientUserIds() == null ? Set.of() : new LinkedHashSet<>(form.recipientUserIds());
        // 规则和邮件同时启用时才要求可投递，关闭时保留已配置的失效收件人。
        boolean sending = form.enabled() && form.emailEnabled();
        if (sending && userIds.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "启用邮件通知时必须配置接收人");
        }
        if (!userIds.isEmpty()) {
            Integer valid = new NamedParameterJdbcTemplate(jdbcTemplate).queryForObject("""
                    SELECT count(*) FROM t_sys_user
                    WHERE id IN (:userIds) AND (NOT :sending OR (enabled AND email IS NOT NULL AND btrim(email)<>''))
                    """, Map.of("userIds", userIds, "sending", sending), Integer.class);
            if (valid == null || valid != userIds.size()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "邮件接收用户不存在、已停用或未配置邮箱");
            }
        }
        jdbcTemplate.update("DELETE FROM t_sys_monitor_alert_rule_recipient WHERE rule_id=?", form.id());
        if (userIds.isEmpty()) {
            return;
        }
        var now = LocalDateTime.now(BusinessTime.ZONE);
        List<Object[]> recipients = new ArrayList<>(userIds.size());
        for (Long userId : userIds) {
            recipients.add(new Object[]{IdWorker.getId(), form.id(), userId, now});
        }
        int[] counts = jdbcTemplate.batchUpdate("""
                INSERT INTO t_sys_monitor_alert_rule_recipient(id,rule_id,user_id,create_time)
                VALUES(?,?,?,?)
                """, recipients);
        for (int count : counts) {
            // 驱动重写批量 INSERT 时，成功的语句可能没有逐行计数。
            if (count != 1 && count != Statement.SUCCESS_NO_INFO) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "告警接收人保存失败");
            }
        }
    }

    private void validateThreshold(Map<String, Object> metadata, MonitorAlertRuleSaveForm form) {
        BigDecimal minimum = new BigDecimal(metadata.get("min_value").toString());
        BigDecimal maximum = metadata.get("max_value") == null
                ? null
                : new BigDecimal(metadata.get("max_value").toString());
        if (form.threshold().compareTo(minimum) < 0
                || maximum != null && form.threshold().compareTo(maximum) > 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "触发阈值超出该规则允许范围");
        }
        if ("BOOLEAN".equals(metadata.get("value_kind"))
                && (form.threshold().compareTo(BigDecimal.ONE) != 0
                        || form.recoveryThreshold() == null
                        || form.recoveryThreshold().compareTo(BigDecimal.ZERO) != 0)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "状态型规则必须使用触发值 1 和恢复值 0");
        }
    }

    private String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
