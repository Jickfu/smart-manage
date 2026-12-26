package sm.domain.sys.scheduler.service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.CronTrigger;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobListener;
import org.quartz.SchedulerException;
import org.springframework.stereotype.Component;

import sm.domain.sys.scheduler.constant.JobExecutionStatus;
import sm.domain.sys.scheduler.constant.JobStatus;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.vo.JobExecutionSnapshotVO;
import sm.system.util.TraceIdUtil;

/**
 * Quartz 全局 Job 监听器：记录每次执行到 t_sys_job_log
 *
 * @author Chekfu
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class JobExecutionListener implements JobListener {

    private static final String EXECUTION_KEY = "__jobExecutionKey__";

    private record ExecutionKey(Long id, LocalDateTime startTime) {
    }

    private final JobLogMapper jobLogMapper;
    private final JobMapper jobMapper;

    @Override
    public String getName() {
        return "JobExecutionListener";
    }

    @Override
    public void jobToBeExecuted(JobExecutionContext context) {
        TraceIdUtil.setTraceId("job-" + UUID.randomUUID());
        try {
            // 只使用受管任务的持久化 ID 关联定义，不能从可修改名称或技术分组反查。
            String managedId = context.getJobDetail().getJobDataMap().getString(ManagedJobIdentity.JOB_ID_KEY);
            if (managedId == null) {
                throw new IllegalStateException("受管任务缺少任务 ID，拒绝执行");
            }
            JobExecutionSnapshotVO snapshot = jobMapper.selectExecutionSnapshot(Long.valueOf(managedId));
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
            logEntity.setInstanceId(resolveInstanceId(context));
            logEntity.setFireInstanceId(context.getFireInstanceId());
            logEntity.setCreateTime(LocalDateTime.now());
            // Quartz 注册与暂停 Trigger 之间存在窗口，其他节点也可能取得触发。手动执行使用独立的一次性 Trigger。
            boolean paused = context.getTrigger() instanceof CronTrigger && JobStatus.PAUSED.name().equals(snapshot.getStatus());
            if (paused) {
                logEntity.setStatus(JobExecutionStatus.SKIPPED.name());
                logEntity.setEndTime(logEntity.getStartTime());
                logEntity.setDurationMs(0L);
                logEntity.setErrorMessage("任务已暂停，跳过本次定时触发");
            }
            if (jobLogMapper.insert(logEntity) != 1) {
                throw new IllegalStateException("任务执行记录写入失败，拒绝执行任务");
            }

            if (paused) {
                context.put(ManagedJobDispatcher.SKIP_PAUSED, true);
            } else {
                context.put(EXECUTION_KEY, new ExecutionKey(logEntity.getId(), logEntity.getStartTime()));
            }
        } catch (RuntimeException exception) {
            TraceIdUtil.clear();
            throw exception;
        }
    }

    @Override
    public void jobExecutionVetoed(JobExecutionContext context) {
        TraceIdUtil.clear();
    }

    @Override
    public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
        ExecutionKey key = (ExecutionKey) context.get(EXECUTION_KEY);
        try {
            if (key == null) {
                return;
            }
            JobLogEntity result = new JobLogEntity();
            LocalDateTime now = LocalDateTime.now();
            result.setEndTime(now);
            result.setDurationMs(java.time.Duration.between(key.startTime(), now).toMillis());
            if (isMutexBusy(jobException)) {
                result.setStatus(JobExecutionStatus.SKIPPED.name());
                result.setErrorMessage(truncate(jobException.getCause().getMessage(), 2000));
            } else if (jobException != null) {
                result.setStatus(JobExecutionStatus.FAILED.name());
                result.setErrorMessage(truncate(jobException.getMessage(), 2000));
            } else {
                result.setStatus(JobExecutionStatus.SUCCESS.name());
            }
            if (updateRunning(key, result) != 1) {
                log.error("任务结果更新未命中运行中的执行记录，需要对账: logId={}, startTime={}", key.id(), key.startTime());
            }
        } catch (RuntimeException exception) {
            log.error("任务执行结果落库失败，执行状态需要对账: execution={}", key, exception);
            if (key != null) {
                markUnknown(key, "任务结果落库失败: " + truncate(exception.getMessage(), 1800));
            }
        } finally {
            TraceIdUtil.clear();
        }
    }

    private int updateRunning(ExecutionKey key, JobLogEntity result) {
        // 只更新终态字段。若第一次数据库更新已提交但响应丢失，UNKNOWN 不得覆盖已确认的终态。
        return jobLogMapper.update(result, new LambdaUpdateWrapper<JobLogEntity>()
                .eq(JobLogEntity::getId, key.id())
                .eq(JobLogEntity::getStartTime, key.startTime())
                .eq(JobLogEntity::getStatus, JobExecutionStatus.RUNNING.name()));
    }

    private void markUnknown(ExecutionKey key, String reason) {
        JobLogEntity unknown = new JobLogEntity();
        unknown.setStatus(JobExecutionStatus.UNKNOWN.name());
        unknown.setErrorMessage(reason);
        try {
            if (updateRunning(key, unknown) != 1) {
                log.error("标记 UNKNOWN 未命中运行中的执行记录，需要对账: logId={}, startTime={}", key.id(), key.startTime());
            }
        } catch (RuntimeException retryException) {
            log.error("任务执行记录标记 UNKNOWN 失败，必须由监控对账: logId={}", key.id(), retryException);
        }
    }

    private boolean isMutexBusy(JobExecutionException exception) {
        return exception != null && exception.getCause() instanceof JobMutexBusyException;
    }

    private String resolveInstanceId(JobExecutionContext context) {
        try {
            return context.getScheduler().getSchedulerInstanceId();
        } catch (SchedulerException exception) {
            throw new IllegalStateException("无法读取 Quartz 实例 ID", exception);
        }
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLen ? value.substring(0, maxLen) : value;
    }
}
