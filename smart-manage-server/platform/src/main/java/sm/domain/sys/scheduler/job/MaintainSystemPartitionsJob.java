package sm.domain.sys.scheduler.job;

import lombok.RequiredArgsConstructor;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;
import org.springframework.stereotype.Component;

import sm.domain.sys.scheduler.contract.SchedulerJobDefinition;

/** 不接收表名、日期或保留参数，归档和淘汰由独立的管理员任务负责。 */
@Component
@RequiredArgsConstructor
@SchedulerJobDefinition(appNumber = "monitor", description = "检查日志与站内信当前及未来六个月分区并自动补建")
public class MaintainSystemPartitionsJob extends QuartzJobBean {
    private final SystemLogPartitionLifecycleManager lifecycleManager;

    @Override
    protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        var issues = lifecycleManager.maintain();
        if (!issues.isEmpty()) {
            throw new JobExecutionException("系统分区维护后仍有异常 " + issues);
        }
    }
}
