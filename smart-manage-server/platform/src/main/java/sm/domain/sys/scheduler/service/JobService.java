package sm.domain.sys.scheduler.service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.CronExpression;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.common.model.vo.ReferenceVO;
import sm.domain.sys.scheduler.constant.JobStatus;
import sm.domain.sys.scheduler.converter.JobConverter;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobEntity;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.form.JobBatchCommandForm;
import sm.domain.sys.scheduler.model.form.JobCommandForm;
import sm.domain.sys.scheduler.model.form.JobListForm;
import sm.domain.sys.scheduler.model.form.JobSaveForm;
import sm.domain.sys.scheduler.model.vo.JobDetailVO;
import sm.domain.sys.scheduler.model.vo.JobListVO;
import sm.system.aop.log.BizLog;
import sm.system.concurrent.DistributedMutex;
import sm.system.concurrent.DistributedMutexBusyException;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.time.BusinessTime;
import sm.system.util.TransactionUtil;

/**
 * 定时任务管理 Service
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class JobService implements SmartInitializingSingleton {
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.of(
            "number", ListSqlQuery.string("a.number", true),
            "jobName", ListSqlQuery.string("a.job_name", true),
            "appName", ListSqlQuery.string("b.name", false),
            "cronExpression", ListSqlQuery.string("a.cron_expression", false),
            "status", ListSqlQuery.enumeration("a.status", true),
            "jobClassName", ListSqlQuery.string("a.job_class_name", false));

    private final JobMapper mapper;
    private final JobLogMapper jobLogMapper;
    private final Scheduler scheduler;
    private final JobTxService txService;
    private final JobConverter converter;
    private final JobDefinitionValidator definitionValidator;
    private final AppReferenceService appReferenceService;
    private final DistributedMutex mutex;

    // ==================== 查询 ====================

    public PageData<JobListVO> listPage(JobListForm form) {
        if (form.getStatus() != null && !form.getStatus().isBlank()) {
            JobStatus.require(form.getStatus());
        }
        Page<JobListVO> result = mapper.selectListPage(new Page<>(form.getPageNum(), form.getPageSize()),
                form, ListSqlQuery.of(form, LIST_FIELDS));
        Map<Long, JobLogEntity> latestLogs = getLatestLogs(result.getRecords().stream().map(JobListVO::getId).toList());
        for (JobListVO item : result.getRecords()) {
            JobLogEntity lastLog = latestLogs.get(item.getId());
            if (lastLog != null) {
                item.setLastExecuteTime(lastLog.getStartTime());
                item.setLastExecuteStatus(lastLog.getStatus());
            }
        }
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), result.getRecords());
    }

    public JobDetailVO detail(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "任务ID不能为空");
        }
        return assembleDetailVO(requireEntity(id));
    }

    // ==================== 增删改 ====================

    @BizLog("保存定时任务")
    @AdministratorOnly
    public Long save(JobSaveForm form) {
        definitionValidator.validate(form);
        Long id = txService.save(form);
        TransactionUtil.afterCommit(() -> synchronizeCurrent(id));
        return id;
    }

    @BizLog("删除定时任务")
    @AdministratorOnly
    public void deleteById(Long id, Integer version) {
        txService.deleteById(id, version);
        TransactionUtil.afterCommit(() -> synchronizeCurrent(id));
    }

    // ==================== 任务操作 ====================

    @BizLog("暂停定时任务")
    @AdministratorOnly
    public void pause(@NotEmpty(message = "任务列表不能为空") @Size(max = JobBatchCommandForm.MAX_SIZE, message = "单次最多操作{max}个任务") List<@NotNull(message = "任务不能为空") JobCommandForm> jobs) {
        txService.pause(jobs);
        TransactionUtil.afterCommit(() -> jobs.forEach(job -> synchronizeCurrent(job.getId())));
    }

    @BizLog("恢复定时任务")
    @AdministratorOnly
    public void resume(@NotEmpty(message = "任务列表不能为空") @Size(max = JobBatchCommandForm.MAX_SIZE, message = "单次最多操作{max}个任务") List<@NotNull(message = "任务不能为空") JobCommandForm> jobs) {
        txService.resume(jobs);
        TransactionUtil.afterCommit(() -> jobs.forEach(job -> synchronizeCurrent(job.getId())));
    }

    /**
     * 以数据库为权威来源重新同步全部任务，并清理带本系统标识的 Quartz 孤儿任务。
     * 该入口用于 Quartz 临时故障恢复，可安全重复执行。
     */
    @BizLog("重新同步定时任务")
    @AdministratorOnly
    public void syncAll() {
        TransactionUtil.afterCommit(this::synchronizeAll);
    }

    /** 数据库定义是权威来源；启动时恢复全部任务，包括用户配置的暂停任务。 */
    @Override
    public void afterSingletonsInstantiated() {
        synchronizeAll();
        try {
            scheduler.start();
        } catch (SchedulerException exception) {
            throw new IllegalStateException("Quartz 任务同步完成后无法启动调度器", exception);
        }
    }

    /** 多实例可能同时启动。未取得锁时先归还连接再短暂等待，超时后由重新同步恢复。 */
    private DistributedMutex.LockHandle lockForSync(Long id) {
        long start = System.nanoTime();
        while (true) {
            try {
                return mutex.acquire("scheduler-sync", id.toString());
            } catch (DistributedMutexBusyException busy) {
                if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(10)) {
                    throw new BizException(ResultEnum.DATA_CONFLICT, "定时任务同步繁忙，请稍后重新同步");
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "定时任务同步已中断，请重新同步");
                }
            }
        }
    }

    private void synchronizeCurrent(Long id) {
        // 定义提交和 Quartz 更新之间可能又有新命令提交，必须取得同一任务的跨实例锁后再读。
        try (var ignored = lockForSync(id)) {
            JobEntity current = mapper.selectById(id);
            if (current == null) {
                removeQuartzJob(id);
            } else {
                synchronize(current);
            }
        }
    }

    private void synchronizeAll() {
        Set<Long> ids = new LinkedHashSet<>(mapper.selectDefinitionIds());
        ids.forEach(this::synchronizeCurrent);
        try {
            for (JobKey jobKey : scheduler.getJobKeys(GroupMatcher.anyJobGroup())) {
                JobDetail detail = scheduler.getJobDetail(jobKey);
                String managedId = detail == null ? null : detail.getJobDataMap().getString(ManagedJobIdentity.JOB_ID_KEY);
                if (managedId == null) {
                    continue;
                }
                Long id = Long.valueOf(managedId);
                boolean expectedKey = ManagedJobIdentity.jobKey(id).equals(jobKey);
                if (expectedKey && ids.contains(id)) {
                    continue;
                }
                // 快照之外的 ID 也可能来自刚完成的新建命令，不能仅凭快照认定为孤儿。
                try (var ignored = lockForSync(id)) {
                    if (!expectedKey || mapper.selectById(id) == null) {
                        scheduler.deleteJob(jobKey);
                    }
                }
            }
        } catch (SchedulerException | NumberFormatException exception) {
            log.error("Quartz 全量同步失败", exception);
            throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "Quartz 全量同步失败");
        }
    }

    @BizLog("立即执行定时任务")
    @AdministratorOnly
    public void trigger(Long id) {
        // Quartz 使用独立数据源，事务内保存的定义尚未同步，立即执行会使用旧参数或在回滚后仍产生副作用。
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "立即执行不能在已有事务中调用，请在提交并完成同步后执行");
        }
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "任务ID不能为空");
        }
        // 与同步使用同一把锁，防止核对后、触发前替换 Quartz 定义。手动执行不重排定时 Trigger。
        try (var ignored = lockForSync(id)) {
            JobEntity entity = requireEntity(id);
            JobDefinitionValidator.requireFutureTrigger(entity.getCronExpression(), new java.util.Date());
            JobDataMap expected = executionData(entity);
            JobKey jobKey = ManagedJobIdentity.jobKey(id);
            JobDetail registered = scheduler.getJobDetail(jobKey);
            if (registered == null || registered.getJobClass() != ManagedJobDispatcher.class
                    || !expected.equals(registered.getJobDataMap())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "任务执行配置尚未同步，请先重新同步");
            }
            // 只提交身份。Quartz 出队时读取最新生效的 JobDetail，携带旧参数会覆盖排队期间同步的新配置。
            scheduler.triggerJob(jobKey);
        } catch (SchedulerException exception) {
            throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "触发任务失败，请检查调度服务并重新同步");
        }
    }

    // ==================== 可选 Job 类列表 ====================

    /**
     * 获取所有可用的 Job 实现类（Spring 容器中所有 Job 类型的 Bean）
     */
    @AdministratorOnly
    public List<Map<String, String>> getAvailableJobClasses() {
        return definitionValidator.availableJobClasses();
    }

    /**
     * 新建任务时的默认值
     */
    @AdministratorOnly
    public Map<String, Object> createNewData() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", JobStatus.PAUSED.name());
        data.put("cronExpression", "0 0 3 * * ?");
        return data;
    }

    public List<java.time.LocalDateTime> previewCron(String cronExpression) {
        return previewCron(cronExpression, java.time.Clock.systemUTC());
    }

    List<java.time.LocalDateTime> previewCron(String cronExpression, java.time.Clock clock) {
        if (cronExpression == null || !CronExpression.isValidExpression(cronExpression.trim())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Cron 表达式不合法");
        }
        try {
            CronExpression expression = new CronExpression(cronExpression.trim());
            java.util.Date cursor = java.util.Date.from(clock.instant());
            java.time.ZoneId zoneId = BusinessTime.ZONE;
            expression.setTimeZone(java.util.TimeZone.getTimeZone(zoneId));
            java.util.ArrayList<java.time.LocalDateTime> result = new java.util.ArrayList<>(5);
            for (int index = 0; index < 5; index++) {
                cursor = expression.getNextValidTimeAfter(cursor);
                if (cursor == null) {
                    break;
                }
                result.add(cursor.toInstant().atZone(zoneId).toLocalDateTime());
            }
            return result;
        } catch (java.text.ParseException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Cron 表达式不合法");
        }
    }

    private JobEntity requireEntity(Long id) {
        JobEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "任务不存在");
        }
        return entity;
    }

    private void synchronize(JobEntity entity) {
        JobDataMap dataMap;
        // 校验与调度共用同一起点，避免有限年份 Cron 在创建触发器时错过最后一次触发。
        var startTime = new java.util.Date();
        CronExpression expression;
        try {
            expression = JobDefinitionValidator.requireFutureTrigger(entity.getCronExpression(), startTime);
            dataMap = executionData(entity);
        } catch (BizException exception) {
            // 已过期或无法执行的定义保留在业务库，删除旧调度项，避免影响健康任务或继续执行旧配置。
            removeQuartzJob(entity.getId());
            log.warn("定时任务已停止调度，请检查任务定义: id={}, reason={}", entity.getId(), exception.getMessage());
            return;
        }
        JobDetail jobDetail = JobBuilder.newJob(ManagedJobDispatcher.class)
                .withIdentity(ManagedJobIdentity.jobKey(entity.getId()))
                .withDescription(entity.getDescription())
                .usingJobData(dataMap)
                .storeDurably()
                .build();
        CronTrigger trigger = TriggerBuilder.newTrigger()
                .withIdentity(ManagedJobIdentity.triggerKey(entity.getId()))
                .forJob(jobDetail.getKey())
                .startAt(startTime)
                .withSchedule(CronScheduleBuilder.cronSchedule(expression)
                        .withMisfireHandlingInstructionDoNothing())
                .build();
        try {
            if (scheduler.checkExists(jobDetail.getKey())) {
                scheduler.addJob(jobDetail, true);
                if (scheduler.checkExists(trigger.getKey())) {
                    scheduler.rescheduleJob(trigger.getKey(), trigger);
                } else {
                    scheduler.scheduleJob(trigger);
                }
            } else {
                scheduler.scheduleJob(jobDetail, trigger);
            }
            // 只调整固定的定时触发器，不能暂停或恢复正在排队的手动执行请求。
            if (JobStatus.PAUSED.name().equals(entity.getStatus())) {
                scheduler.pauseTrigger(trigger.getKey());
            } else {
                scheduler.resumeTrigger(trigger.getKey());
            }
        } catch (SchedulerException exception) {
            log.error("Quartz 任务同步失败: id={}, name={}", entity.getId(), entity.getJobName(), exception);
            throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "Quartz 任务同步失败，可执行重新同步恢复");
        }
    }

    /** 注册和手动触发共用实际执行配置，按解析后的参数比较，忽略 JSON 空白和字段顺序。 */
    private JobDataMap executionData(JobEntity entity) {
        definitionValidator.resolveJobClass(entity.getJobClassName());
        JobDataMap dataMap = new JobDataMap(definitionValidator.parseJobData(entity.getJobData()));
        dataMap.put(ManagedJobIdentity.JOB_ID_KEY, entity.getId().toString());
        dataMap.put(ManagedJobDispatcher.TARGET_CLASS_KEY, entity.getJobClassName());
        if (entity.getMutexKey() != null && !entity.getMutexKey().isBlank()) {
            dataMap.put(ManagedJobDispatcher.MUTEX_KEY, entity.getMutexKey());
        }
        return dataMap;
    }

    private void removeQuartzJob(Long jobId) {
        try {
            scheduler.deleteJob(ManagedJobIdentity.jobKey(jobId));
        } catch (SchedulerException exception) {
            log.error("Quartz 任务删除失败: id={}", jobId, exception);
            throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "Quartz 任务删除失败，可执行重新同步恢复");
        }
    }

    // ==================== 内部方法 ====================

    /**
     * 获取某个任务的最后一次执行日志
     */
    private JobLogEntity getLastLog(Long jobId) {
        LambdaQueryWrapper<JobLogEntity> qw = new LambdaQueryWrapper<JobLogEntity>()
                .eq(JobLogEntity::getJobId, jobId)
                .orderByDesc(JobLogEntity::getCreateTime);
        Page<JobLogEntity> page = jobLogMapper.selectPage(new Page<>(1, 1, false), qw);
        return page.getRecords().isEmpty() ? null : page.getRecords().get(0);
    }

    private Map<Long, JobLogEntity> getLatestLogs(List<Long> jobIds) {
        if (jobIds.isEmpty()) {
            return Map.of();
        }
        return jobLogMapper.selectLatestByJobIds(jobIds).stream()
                .collect(Collectors.toMap(JobLogEntity::getJobId, logEntity -> logEntity));
    }

    private JobDetailVO assembleDetailVO(JobEntity entity) {
        JobDetailVO vo = converter.toDetailVO(entity);
        AppEntity app = appReferenceService.require(entity.getAppId());
        vo.setApp(new ReferenceVO(app.getId(), app.getNumber(), app.getName()));
        JobLogEntity lastLog = getLastLog(entity.getId());
        if (lastLog != null) {
            vo.setLastExecuteTime(lastLog.getStartTime());
            vo.setLastExecuteStatus(lastLog.getStatus());
        }
        try {
            TriggerKey triggerKey = ManagedJobIdentity.triggerKey(entity.getId());
            Trigger trigger = scheduler.getTrigger(triggerKey);
            if (trigger != null && trigger.getNextFireTime() != null) {
                vo.setNextFireTime(trigger.getNextFireTime().toInstant()
                        .atZone(BusinessTime.ZONE).toLocalDateTime());
            }
        } catch (SchedulerException exception) {
            log.debug("获取下次触发时间失败: {}", entity.getJobName(), exception);
        }
        return vo;
    }
}
