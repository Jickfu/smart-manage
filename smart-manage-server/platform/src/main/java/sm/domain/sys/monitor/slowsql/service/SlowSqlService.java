package sm.domain.sys.monitor.slowsql.service;

import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.common.service.MonitorRoutingGateway;
import sm.domain.sys.monitor.slowsql.model.form.SlowSqlCommandForm;
import sm.domain.sys.monitor.slowsql.model.form.SlowSqlTargetForm;
import sm.domain.sys.monitor.slowsql.model.vo.SlowSqlSnapshotVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

/** 多实例 Druid 慢 SQL 统计的唯一公开业务入口。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class SlowSqlService {
    private final MonitorInstanceRegistry instanceRegistry;
    private final MonitorRoutingGateway routingGateway;
    private final SlowSqlStatAccessor accessor;

    public SlowSqlSnapshotVO snapshot(String instanceId, UUID startupId) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(instanceId);
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localSnapshot(startupId)
                : routingGateway.get(instance, "/sys/monitor/internal/slow-sql/snapshot?startupId=" + startupId, SlowSqlSnapshotVO.class);
    }

    @BizLog(value = "调整慢SQL监控阈值", recordResponse = false)
    public SlowSqlSnapshotVO updateThreshold(SlowSqlCommandForm form) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(form.getInstanceId());
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localUpdateThreshold(form)
                : routingGateway.post(instance, "/sys/monitor/internal/slow-sql/threshold", form,
                        SlowSqlSnapshotVO.class);
    }

    @BizLog(value = "清空慢SQL内存统计", recordRequest = false, recordResponse = false)
    public SlowSqlSnapshotVO clear(SlowSqlTargetForm form) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(form.getInstanceId());
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localClear(form)
                : routingGateway.post(instance, "/sys/monitor/internal/slow-sql/clear", form,
                        SlowSqlSnapshotVO.class);
    }

    public SlowSqlSnapshotVO localSnapshot(UUID startupId) {
        instanceRegistry.checkCurrentStartup(startupId);
        return accessor.snapshot(instanceRegistry.currentInstanceId());
    }

    public SlowSqlSnapshotVO localUpdateThreshold(SlowSqlCommandForm form) {
        instanceRegistry.checkCurrentStartup(form.getStartupId());
        return accessor.updateThreshold(instanceRegistry.currentInstanceId(), form.getThresholdMs());
    }

    public SlowSqlSnapshotVO localClear(SlowSqlTargetForm form) {
        instanceRegistry.checkCurrentStartup(form.getStartupId());
        return accessor.clear(instanceRegistry.currentInstanceId());
    }
}
