package sm.domain.sys.scheduler.service;

import java.time.LocalDateTime;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.CronTrigger;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobListener;
import org.quartz.SchedulerException;
import org.springframework.stereotype.Service;

import sm.domain.sys.scheduler.constant.JobExecutionStatus;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.system.util.TraceIdUtil;

/**
 * Quartz 全局 Job 监听器：登记执行并在结束时同步最近一次执行摘要
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class JobExecutionService implements JobListener {

    private static final String EXECUTION_KEY = "__jobExecutionKey__";

    private record ExecutionKey(Long jobId, Long id, LocalDateTime startTime) {
    }

    private final JobExecutionTxService txService;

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
            JobLogEntity logEntity = txService.start(Long.valueOf(managedId), context.getTrigger() instanceof CronTrigger,
                    resolveInstanceId(context), context.getFireInstanceId());
            if (JobExecutionStatus.SKIPPED.name().equals(logEntity.getStatus())) {
                context.put(ManagedJobDispatcher.SKIP_PAUSED, true);
            } else {
                context.put(EXECUTION_KEY, new ExecutionKey(logEntity.getJobId(), logEntity.getId(), logEntity.getStartTime()));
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
                // 保留任务主动给出的运行摘要，包装的底层异常则可能包含 SQL、凭据或请求正文。
                Throwable cause = jobException.getCause();
                result.setErrorMessage(cause == null ? truncate(jobException.getMessage(), 2000) : "任务执行异常: " + cause.getClass().getName());
            } else {
                result.setStatus(JobExecutionStatus.SUCCESS.name());
            }
            if (updateRunning(key, result) != 1) {
                log.error("任务结果更新未命中运行中的执行记录，需要对账: logId={}, startTime={}", key.id(), key.startTime());
            }
        } catch (RuntimeException exception) {
            log.error("任务执行结果落库失败，执行状态需要对账: execution={}, errorType={}, traceId={}", key, exception.getClass().getName(), TraceIdUtil.getTraceId());
            if (key != null) {
                markUnknown(key, "任务结果落库失败: " + exception.getClass().getName());
            }
        } finally {
            TraceIdUtil.clear();
        }
    }

    private int updateRunning(ExecutionKey key, JobLogEntity result) {
        return txService.finish(key.jobId(), key.id(), key.startTime(), result);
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
            log.error("任务执行记录标记 UNKNOWN 失败，必须由监控对账: execution={}, errorType={}, traceId={}", key, retryException.getClass().getName(), TraceIdUtil.getTraceId());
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
