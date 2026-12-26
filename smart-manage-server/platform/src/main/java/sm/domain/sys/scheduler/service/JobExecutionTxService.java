package sm.domain.sys.scheduler.service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.scheduler.constant.JobExecutionStatus;
import sm.domain.sys.scheduler.constant.JobStatus;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.vo.JobExecutionSnapshotVO;
import sm.system.util.TraceIdUtil;

/** 每次登记和写回分别提交执行记录与摘要，任务本身在这两个短事务之间运行。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class JobExecutionTxService {
    private final JobLogMapper jobLogMapper;
    private final JobMapper jobMapper;

    public JobLogEntity start(Long jobId, boolean scheduled, String instanceId, String fireInstanceId) {
        JobExecutionSnapshotVO snapshot = jobMapper.selectExecutionSnapshot(jobId);
        if (snapshot == null) {
            throw new IllegalStateException("任务或所属应用已不存在，拒绝执行");
        }
        JobLogEntity logEntity = new JobLogEntity();
        logEntity.setJobId(snapshot.getJobId());
        logEntity.setJobName(snapshot.getJobName());
        logEntity.setDomainId(snapshot.getDomainId());
        logEntity.setDomainName(snapshot.getDomainName());
        logEntity.setAppId(snapshot.getAppId());
        logEntity.setAppName(snapshot.getAppName());
        // 入库前固定为 PostgreSQL 的微秒精度，避免驱动舍入后跨秒或跨月，终态写回直接复用原分区键。
        logEntity.setStartTime(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
        logEntity.setStatus(JobExecutionStatus.RUNNING.name());
        logEntity.setTraceId(TraceIdUtil.getTraceId());
        logEntity.setInstanceId(instanceId);
        logEntity.setFireInstanceId(fireInstanceId);
        logEntity.setCreateTime(LocalDateTime.now());
        // Quartz 注册与暂停 Trigger 之间存在窗口，其他节点也可能取得触发。手动执行使用独立的一次性 Trigger。
        boolean paused = scheduled && JobStatus.PAUSED.name().equals(snapshot.getStatus());
        if (paused) {
            logEntity.setStatus(JobExecutionStatus.SKIPPED.name());
            logEntity.setEndTime(logEntity.getStartTime());
            logEntity.setDurationMs(0L);
            logEntity.setErrorMessage("任务已暂停，跳过本次定时触发");
        }
        if (jobLogMapper.insert(logEntity) != 1) {
            throw new IllegalStateException("任务执行记录写入失败，拒绝执行任务");
        }
        jobMapper.startRuntime(logEntity);
        return logEntity;
    }

    public int finish(Long jobId, Long executionId, LocalDateTime startTime, JobLogEntity result) {
        // 如果第一次提交成功但响应丢失，重试标记 UNKNOWN 不能覆盖已确认的终态。
        int updated = jobLogMapper.update(result, new LambdaUpdateWrapper<JobLogEntity>()
                .eq(JobLogEntity::getId, executionId)
                .eq(JobLogEntity::getStartTime, startTime)
                .eq(JobLogEntity::getStatus, JobExecutionStatus.RUNNING.name()));
        if (updated == 1) {
            jobMapper.finishRuntime(jobId, executionId, startTime, result);
        }
        return updated;
    }
}
