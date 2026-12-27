package sm.domain.sys.monitor.runtime.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 实例退役是目录生命周期命令，与“故障恢复”语义无关。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class MonitorInstanceLifecycleTxService {
    private final JdbcTemplate jdbcTemplate;
    private final MonitorInstanceRegistry registry;

    void retire(String instanceId, long catalogVersion) {
        // 与登记 UPSERT 串行。等待行锁期间同名实例可能已经恢复，必须在取得锁后再核对实际租约。
        // 即使恢复后再次离线，也必须重新确认，避免误关新一轮离线事件。
        if (jdbcTemplate.queryForList("""
                SELECT instance_id FROM t_sys_monitor_instance WHERE instance_id=? AND lifecycle='ACTIVE'
                AND (EXTRACT(EPOCH FROM last_seen_time)*1000000)::bigint=? FOR UPDATE
                """, String.class, instanceId, catalogVersion).isEmpty()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "实例已变更或退役，请刷新后重新确认");
        }
        if (registry.hasRegistration(instanceId)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "在线实例不能退役，请先停止该实例");
        }
        int changed = jdbcTemplate.update(
                """
            UPDATE t_sys_monitor_instance SET lifecycle='RETIRED',retired_at=LOCALTIMESTAMP
            WHERE instance_id=? AND lifecycle='ACTIVE'
            """,
                instanceId);
        if (changed != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "实例不存在或已退役");
        }
        jdbcTemplate.update(
                """
        UPDATE t_sys_monitor_alert_incident SET status='CLOSED',close_reason='INSTANCE_RETIRED',
        last_evaluated_at=LOCALTIMESTAMP,version=version+1
                WHERE scope_type='INSTANCE' AND scope_id=? AND status IN ('PENDING','FIRING')
        """,
                instanceId);
        jdbcTemplate.update(
                """
        UPDATE t_sys_monitor_alert_notification SET status='SKIPPED',completed_time=LOCALTIMESTAMP,
        error_message='应用实例已退役',claimed_time=NULL
        WHERE notification_type IN ('FIRING','REPEAT') AND status IN ('PENDING','PROCESSING')
        AND incident_id IN (SELECT id FROM t_sys_monitor_alert_incident
                            WHERE scope_type='INSTANCE' AND scope_id=?)
        """,
                instanceId);
    }
}
