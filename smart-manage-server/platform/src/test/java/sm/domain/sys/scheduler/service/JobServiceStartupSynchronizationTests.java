package sm.domain.sys.scheduler.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.quartz.impl.StdSchedulerFactory;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.scheduler.converter.JobConverter;
import sm.domain.sys.scheduler.job.CleanTempFileJob;
import sm.domain.sys.scheduler.job.DispatchEmailJob;
import sm.domain.sys.scheduler.job.SystemLogPartitionLifecycleManager;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobEntity;
import sm.domain.sys.scheduler.model.form.JobBatchCommandForm;
import sm.system.concurrent.DistributedMutex;
import sm.system.concurrent.DistributedMutexBusyException;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JobServiceStartupSynchronizationTests {
    @Test
    void batchCommandRejectsNullJobsBeforeEnteringTheTransaction() {
        var form = new JobBatchCommandForm();
        form.setJobs(java.util.Collections.singletonList(null));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertEquals("任务不能为空", factory.getValidator().validate(form).iterator().next().getMessage());
        }
    }

    @Test
    void manualTriggerRejectsAnUncommittedDefinition() throws Exception {
        Scheduler scheduler = mock(Scheduler.class);
        var mapper = mock(JobMapper.class);
        var service = new JobService(mapper, null, scheduler, null, null, null, null, null, mock(SystemLogPartitionLifecycleManager.class));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertTrue(assertThrows(BizException.class, () -> service.trigger(1L)).getMessage().contains("提交并完成同步"));
            verify(mapper, never()).selectById(1L);
            verify(scheduler, never()).triggerJob(any(JobKey.class));
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }

    private static Scheduler inMemoryScheduler(String name) throws SchedulerException {
        var properties = new java.util.Properties();
        properties.setProperty("org.quartz.scheduler.instanceName", name);
        properties.setProperty("org.quartz.threadPool.threadCount", "1");
        properties.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
        return new StdSchedulerFactory(properties).getScheduler();
    }

    @Test
    void queuedManualTriggerSurvivesPausedResyncAndExecutesLatestConfiguration() throws Exception {
        var scheduler = inMemoryScheduler("sm-test-pending-manual-trigger");
        try {
            var executed = new CompletableFuture<JobDataMap>();
            Job original = context -> executed.completeExceptionally(new AssertionError("不应执行原任务类"));
            Job latest = context -> executed.complete(context.getMergedJobDataMap());
            var application = mock(ApplicationContext.class);
            when(application.getBeansOfType(Job.class)).thenReturn(Map.of("original", original, "latest", latest));
            var validator = new JobDefinitionValidator(application, JsonMapper.builder().build(), null);
            var mutex = mock(DistributedMutex.class);
            scheduler.setJobFactory((bundle, source) -> new ManagedJobDispatcher(application, mutex));
            var mapper = mock(JobMapper.class);
            var entity = task(1L, "手动执行", "PAUSED", false);
            entity.setJobClassName(original.getClass().getName());
            entity.setJobData("{\"outdated\":true}");
            when(mapper.selectDefinitionIds()).thenReturn(List.of(1L));
            when(mapper.selectById(1L)).thenReturn(entity);
            var service = new JobService(mapper, null, scheduler, null, null, validator, null, mutex, mock(SystemLogPartitionLifecycleManager.class));

            // 保持扫描线程停止，确保重新同步发生在手动请求入队之后、实际取出之前。
            service.syncAll();
            service.trigger(1L);
            entity.setJobClassName(latest.getClass().getName());
            entity.setJobData("{\"batchSize\":42}");
            entity.setMutexKey("updated");
            service.syncAll();
            assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(ManagedJobIdentity.triggerKey(1L)));

            scheduler.start();
            var parameters = executed.get(5, TimeUnit.SECONDS);
            assertEquals(42, parameters.get("batchSize"));
            assertFalse(parameters.containsKey("outdated"));
            verify(mutex).acquire("scheduler", "updated");
        } finally {
            scheduler.shutdown(true);
        }
    }

    @Test
    void expiredAndInvalidDefinitionsAreUnscheduledWithoutBlockingHealthyJobs() throws Exception {
        Scheduler scheduler = inMemoryScheduler("sm-test-invalid-definitions");
        try {
            JobEntity expired = task(1L, "已到期", "ENABLED", false);
            expired.setCronExpression("0 0 0 1 1 ? 2024");
            JobEntity invalid = task(2L, "历史坏参数", "PAUSED", false);
            invalid.setJobData("null");
            JobEntity healthy = task(3L, "正常任务", "PAUSED", false);
            for (JobEntity stale : List.of(expired, invalid)) {
                scheduler.addJob(JobBuilder.newJob(ManagedJobDispatcher.class)
                        .withIdentity(ManagedJobIdentity.jobKey(stale.getId())).storeDurably().build(), true);
            }
            JobMapper mapper = mock(JobMapper.class);
            when(mapper.selectDefinitionIds()).thenReturn(List.of(1L, 2L, 3L));
            when(mapper.selectById(1L)).thenReturn(expired);
            when(mapper.selectById(2L)).thenReturn(invalid);
            when(mapper.selectById(3L)).thenReturn(healthy);
            var context = mock(ApplicationContext.class);
            when(context.getBeansOfType(Job.class)).thenReturn(Map.of("clean", new CleanTempFileJob(null, null)));
            var validator = new JobDefinitionValidator(context, JsonMapper.builder().build(), mock(AppReferenceService.class));
            var service = new JobService(mapper, mock(JobLogMapper.class), scheduler, mock(JobTxService.class),
                    mock(JobConverter.class), validator, mock(AppReferenceService.class), mock(DistributedMutex.class), mock(SystemLogPartitionLifecycleManager.class));
            service.afterSingletonsInstantiated();
            assertTrue(scheduler.isStarted());
            assertEquals(Set.of(ManagedJobIdentity.jobKey(3L)), scheduler.getJobKeys(GroupMatcher.anyJobGroup()));
            assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(ManagedJobIdentity.triggerKey(3L)));
        } finally {
            scheduler.shutdown(true);
        }
    }

    @Test
    void manualTriggerReportsInvalidDefinitionWithoutInvokingQuartz() throws Exception {
        JobEntity expired = task(1L, "已到期", "ENABLED", false);
        expired.setCronExpression("0 0 0 1 1 ? 2024");
        JobEntity invalid = task(2L, "历史坏参数", "PAUSED", false);
        invalid.setJobData("null");
        JobMapper mapper = mock(JobMapper.class);
        when(mapper.selectById(1L)).thenReturn(expired);
        when(mapper.selectById(2L)).thenReturn(invalid);
        var context = mock(ApplicationContext.class);
        when(context.getBeansOfType(Job.class)).thenReturn(Map.of("clean", new CleanTempFileJob(null, null)));
        var validator = new JobDefinitionValidator(context, JsonMapper.builder().build(), mock(AppReferenceService.class));
        Scheduler scheduler = mock(Scheduler.class);
        var service = new JobService(mapper, mock(JobLogMapper.class), scheduler, mock(JobTxService.class),
                mock(JobConverter.class), validator, mock(AppReferenceService.class), mock(DistributedMutex.class), mock(SystemLogPartitionLifecycleManager.class));

        assertTrue(assertThrows(BizException.class, () -> service.trigger(1L)).getMessage().contains("请修改任务定义"));
        assertTrue(assertThrows(BizException.class, () -> service.trigger(2L)).getMessage().contains("JSON 对象"));
        verify(scheduler, never()).getJobDetail(any());
        verify(scheduler, never()).triggerJob(any(JobKey.class));
    }

    @Test
    void manualTriggerChecksRegisteredExecutionDataUnderTheSyncLock() throws Exception {
        var entity = task(3L, "暂停的任务", "PAUSED", false);
        entity.setJobData("{\"first\":1,\"second\":[2]}");
        entity.setMutexKey("storage");
        var mapper = mock(JobMapper.class);
        when(mapper.selectDefinitionIds()).thenReturn(List.of(3L));
        when(mapper.selectById(3L)).thenReturn(entity);
        var context = mock(ApplicationContext.class);
        when(context.getBeansOfType(Job.class)).thenReturn(Map.of(
                "clean", new CleanTempFileJob(null, null), "email", new DispatchEmailJob(null)));
        var validator = new JobDefinitionValidator(context, JsonMapper.builder().build(), mock(AppReferenceService.class));
        var scheduler = mock(Scheduler.class);
        var mutex = mock(DistributedMutex.class);
        var service = new JobService(mapper, null, scheduler, null, null, validator, null, mutex, mock(SystemLogPartitionLifecycleManager.class));
        var key = ManagedJobIdentity.jobKey(3L);
        assertTrue(assertThrows(BizException.class, () -> service.trigger(3L)).getMessage().contains("重新同步"));

        service.syncAll();
        var registered = ArgumentCaptor.forClass(JobDetail.class);
        verify(scheduler).scheduleJob(registered.capture(), any(Trigger.class));
        when(scheduler.getJobDetail(key)).thenReturn(registered.getValue());
        // 模拟数据库已提交，Quartz 同步未完成。任一执行参数变更都不能使用旧配置。
        entity.setJobData("{\"first\":1,\"second\":[3]}");
        assertThrows(BizException.class, () -> service.trigger(3L));
        entity.setJobData("{ \"second\":[2], \"first\":1 }");
        entity.setMutexKey(null);
        assertThrows(BizException.class, () -> service.trigger(3L));
        entity.setMutexKey("storage");
        entity.setJobClassName(DispatchEmailJob.class.getName());
        assertThrows(BizException.class, () -> service.trigger(3L));
        verify(scheduler, never()).triggerJob(any(JobKey.class));

        clearInvocations(mapper, scheduler, mutex);
        var lock = mock(DistributedMutex.LockHandle.class);
        when(mutex.acquire("scheduler-sync", "3")).thenReturn(lock);
        entity.setJobClassName(CleanTempFileJob.class.getName());
        service.trigger(3L);
        var order = inOrder(mutex, mapper, scheduler, lock);
        order.verify(mutex).acquire("scheduler-sync", "3");
        order.verify(mapper).selectById(3L);
        order.verify(scheduler).getJobDetail(key);
        order.verify(scheduler).triggerJob(key);
        order.verify(lock).close();
        verify(scheduler, never()).rescheduleJob(any(), any());
    }

    @Test
    void cronPreviewUsesSameBeijingBoundaryAsTrigger() {
        var service = new JobService(mock(JobMapper.class), mock(JobLogMapper.class), mock(Scheduler.class),
                mock(JobTxService.class), mock(JobConverter.class), mock(JobDefinitionValidator.class),
                mock(AppReferenceService.class), mock(DistributedMutex.class), mock(SystemLogPartitionLifecycleManager.class));
        var clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-31T15:59:59Z"), java.time.ZoneOffset.UTC);
        assertEquals(java.time.LocalDateTime.of(2027, 1, 1, 0, 0),
                service.previewCron("0 0 0 * * ?", clock).getFirst());
    }

    @Test
    void startupRestoresAllDefinitionsAndOnlyRemovesManagedOrphans() throws Exception {
        JobMapper mapper = mock(JobMapper.class);
        Scheduler scheduler = mock(Scheduler.class);
        JobDefinitionValidator validator = mock(JobDefinitionValidator.class);
        JobEntity systemJob = task(1L, "系统任务", "ENABLED", true);
        JobEntity userJob = task(2L, "用户任务", "PAUSED", false);
        when(mapper.selectDefinitionIds()).thenReturn(List.of(1L, 2L));
        when(mapper.selectById(1L)).thenReturn(systemJob);
        when(mapper.selectById(2L)).thenReturn(userJob);
        doReturn(CleanTempFileJob.class).when(validator).resolveJobClass(any());
        when(validator.parseJobData(any())).thenReturn(Map.of());
        JobKey orphanKey = ManagedJobIdentity.jobKey(3L);
        JobKey externalKey = JobKey.jobKey("external", "external");
        when(scheduler.getJobKeys(any(GroupMatcher.class))).thenReturn(Set.of(orphanKey, externalKey));
        when(scheduler.getJobDetail(orphanKey)).thenReturn(JobBuilder.newJob(ManagedJobDispatcher.class)
                .withIdentity(orphanKey).usingJobData(ManagedJobIdentity.JOB_ID_KEY, "3").build());
        when(scheduler.getJobDetail(externalKey)).thenReturn(JobBuilder.newJob(CleanTempFileJob.class)
                .withIdentity(externalKey).build());
        var partitions = mock(SystemLogPartitionLifecycleManager.class);
        JobService service = new JobService(mapper, mock(JobLogMapper.class), scheduler,
                mock(JobTxService.class), mock(JobConverter.class), validator, mock(AppReferenceService.class), mock(DistributedMutex.class), partitions);

        service.afterSingletonsInstantiated();
        var startupOrder = inOrder(partitions, scheduler);
        startupOrder.verify(partitions).maintain();
        startupOrder.verify(scheduler).start();

        ArgumentCaptor<JobDetail> details = ArgumentCaptor.forClass(JobDetail.class);
        ArgumentCaptor<Trigger> triggers = ArgumentCaptor.forClass(Trigger.class);
        verify(scheduler, times(2)).scheduleJob(details.capture(), triggers.capture());
        for (Trigger trigger : triggers.getAllValues()) {
            assertEquals("Asia/Shanghai", ((CronTrigger) trigger).getTimeZone().getID());
        }
        assertEquals(List.of(ManagedJobIdentity.jobKey(1L), ManagedJobIdentity.jobKey(2L)),
                details.getAllValues().stream().map(JobDetail::getKey).toList());
        assertEquals(List.of(ManagedJobIdentity.triggerKey(1L), ManagedJobIdentity.triggerKey(2L)),
                triggers.getAllValues().stream().map(Trigger::getKey).toList());
        verify(scheduler).resumeTrigger(ManagedJobIdentity.triggerKey(1L));
        verify(scheduler).pauseTrigger(ManagedJobIdentity.triggerKey(2L));
        verify(scheduler).deleteJob(orphanKey);
        verify(scheduler, never()).deleteJob(externalKey);
        verify(scheduler).start();

        // 改名称和业务应用后继续更新同一 Quartz 身份，不产生第二套调度项。
        userJob.setJobName("重命名任务");
        userJob.setAppId(30L);
        when(scheduler.checkExists(any(JobKey.class))).thenReturn(true);
        when(scheduler.checkExists(any(TriggerKey.class))).thenReturn(true);
        service.afterSingletonsInstantiated();
        verify(scheduler).rescheduleJob(eq(ManagedJobIdentity.triggerKey(2L)), any());
        verify(scheduler, times(2)).scheduleJob(any(JobDetail.class), any(Trigger.class));
        verify(scheduler, times(2)).start();
    }

    @Test
    void fullSyncRereadsPausedDefinitionAndKeepsJobCreatedDuringScan() throws Exception {
        var mapper = mock(JobMapper.class);
        var scheduler = mock(Scheduler.class);
        var validator = mock(JobDefinitionValidator.class);
        var mutex = mock(DistributedMutex.class);
        var service = new JobService(mapper, mock(JobLogMapper.class), scheduler,
                mock(JobTxService.class), mock(JobConverter.class), validator, mock(AppReferenceService.class), mutex, mock(SystemLogPartitionLifecycleManager.class));
        when(mapper.selectDefinitionIds()).thenReturn(List.of(1L));
        when(mapper.selectById(1L)).thenReturn(task(1L, "旧快照", "ENABLED", false));
        when(mutex.acquire("scheduler-sync", "1"))
                .thenThrow(new DistributedMutexBusyException("1")).thenAnswer(invocation -> {
                    // 取得互斥锁前，另一实例完成了暂停。
                    when(mapper.selectById(1L)).thenReturn(task(1L, "已暂停", "PAUSED", false));
                    return mock(DistributedMutex.LockHandle.class);
                });
        doReturn(CleanTempFileJob.class).when(validator).resolveJobClass(any());
        when(validator.parseJobData(any())).thenReturn(Map.of());
        var newKey = ManagedJobIdentity.jobKey(2L);
        when(scheduler.getJobKeys(any(GroupMatcher.class))).thenAnswer(invocation -> {
            // 清理开始时，另一实例已提交新任务并写入 Quartz。
            when(mapper.selectById(2L)).thenReturn(task(2L, "新任务", "ENABLED", false));
            return Set.of(newKey);
        });
        when(scheduler.getJobDetail(newKey)).thenReturn(JobBuilder.newJob(ManagedJobDispatcher.class)
                .withIdentity(newKey).usingJobData(ManagedJobIdentity.JOB_ID_KEY, "2").build());

        service.syncAll();

        verify(scheduler).pauseTrigger(ManagedJobIdentity.triggerKey(1L));
        verify(scheduler, never()).resumeTrigger(any());
        verify(mutex).acquire("scheduler-sync", "2");
        verify(scheduler, never()).deleteJob(newKey);
    }

    @Test
    void startupDoesNotStartSchedulerWhenManagedTaskRepairFails() throws Exception {
        JobMapper mapper = mock(JobMapper.class);
        Scheduler scheduler = mock(Scheduler.class);
        JobDefinitionValidator validator = mock(JobDefinitionValidator.class);
        when(mapper.selectDefinitionIds()).thenReturn(List.of(1L));
        when(mapper.selectById(1L)).thenReturn(task(1L, "系统任务", "ENABLED", true));
        doReturn(CleanTempFileJob.class).when(validator).resolveJobClass(any());
        when(validator.parseJobData(any())).thenReturn(Map.of());
        doThrow(new SchedulerException("broken trigger")).when(scheduler).scheduleJob(any(JobDetail.class), any(Trigger.class));
        JobService service = new JobService(mapper, mock(JobLogMapper.class), scheduler,
                mock(JobTxService.class), mock(JobConverter.class), validator, mock(AppReferenceService.class), mock(DistributedMutex.class), mock(SystemLogPartitionLifecycleManager.class));

        assertThrows(BizException.class, service::afterSingletonsInstantiated);

        verify(scheduler, never()).start();
    }

    private static JobEntity task(Long id, String name, String status, boolean system) {
        JobEntity entity = new JobEntity();
        entity.setId(id);
        entity.setJobName(name);
        entity.setAppId(31L);
        entity.setJobClassName(CleanTempFileJob.class.getName());
        entity.setCronExpression("0 0/30 * * * ?");
        entity.setJobData("{}");
        entity.setStatus(status);
        entity.setIsSystem(system);
        return entity;
    }
}
