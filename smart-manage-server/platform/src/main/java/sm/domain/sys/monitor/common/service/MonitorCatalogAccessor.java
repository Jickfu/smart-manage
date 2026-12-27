package sm.domain.sys.monitor.common.service;

import java.time.Instant;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import sm.system.time.BusinessTime;

/** 将 Redis 在线态同步为可追溯目录；内部地址刻意不持久化。 */
@Component
@RequiredArgsConstructor
class MonitorCatalogAccessor {
    private final JdbcTemplate jdbcTemplate;

    @Transactional(rollbackFor = Exception.class)
    void touch(MonitorInstanceRegistry.RegisteredInstance instance, Runnable verifyLease) {
        LocalDateTime seenTime = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(instance.getLastSeenTime()), BusinessTime.ZONE);
        jdbcTemplate.update(
                """
INSERT INTO t_sys_monitor_host(id,host_id,host_name,os_name,os_version,arch,first_seen_time,last_seen_time)
VALUES(?,?,?,?,?,?,?,?)
ON CONFLICT(host_id) DO UPDATE SET host_name=EXCLUDED.host_name,os_name=EXCLUDED.os_name,
os_version=EXCLUDED.os_version,arch=EXCLUDED.arch,last_seen_time=EXCLUDED.last_seen_time
""",
                IdWorker.getId(),
                instance.getHostId(),
                instance.getHostName(),
                instance.getOsName(),
                instance.getOsVersion(),
                instance.getArch(),
                seenTime,
                seenTime);
        jdbcTemplate.update(
                """
INSERT INTO t_sys_monitor_instance(id,instance_id,host_id,application_name,application_version,
first_seen_time,last_seen_time,last_start_time) VALUES(?,?,?,?,?,?,?,?)
ON CONFLICT(instance_id) DO UPDATE SET host_id=EXCLUDED.host_id,application_name=EXCLUDED.application_name,
application_version=EXCLUDED.application_version,last_seen_time=EXCLUDED.last_seen_time,
last_start_time=EXCLUDED.last_start_time,lifecycle='ACTIVE',retired_at=NULL
""",
                IdWorker.getId(),
                instance.getInstanceId(),
                instance.getHostId(),
                instance.getApplicationName(),
                instance.getApplicationVersion(),
                seenTime,
                seenTime,
                LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(instance.getStartTime()), BusinessTime.ZONE));
        // UPSERT 已持有目录行锁，确认迟到的心跳仍有权提交。租约已转移时整笔回滚，不能覆盖新进程。
        verifyLease.run();
    }
}
