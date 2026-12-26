package sm.domain.sys.scheduler.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;
import org.springframework.stereotype.Component;

import sm.domain.sys.scheduler.contract.SchedulerJobDefinition;

/** 将超过在线保留期的完整月日志分区转入历史父表。 */
@Component
@Slf4j
@RequiredArgsConstructor
@SchedulerJobDefinition(appNumber = "monitor", description = "将系统日志的到期完整月分区转入历史父表", parameterTemplate = "{\"loginLogHotDays\":180,\"operateLogHotDays\":180,\"sqlLogHotDays\":180,"
        + "\"scriptLogHotDays\":180,\"jobLogHotDays\":90,\"openApiLogHotDays\":180,\"maxPartitionsPerRun\":12}")
public class ArchiveSystemLogJob extends QuartzJobBean {
    private final SystemLogPartitionLifecycleManager lifecycleManager;

    @Override
    protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        SystemLogLifecycleSettings settings = SystemLogLifecycleSettings.archive(context.getMergedJobDataMap());
        var result = lifecycleManager.archive(settings);
        log.info("系统日志分区转储完成，已归档={}，未决分区={}", result.archived(), result.blocked());
        if (!result.blocked().isEmpty()) {
            throw new JobExecutionException("已转储 " + result.archived() + " 个分区，需对账后再转储 " + result.blocked());
        }
    }
}
