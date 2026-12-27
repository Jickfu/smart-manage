package sm.domain.sys.scheduler.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.Scheduler;
import org.quartz.SimpleTrigger;

import sm.domain.sys.scheduler.job.CleanTempFileJob;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobEntity;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.vo.JobExecutionSnapshotVO;
import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JobExecutionListenerTests {

    private final JobLogMapper jobLogMapper = mock(JobLogMapper.class);
    private final JobMapper jobMapper = mock(JobMapper.class);
    private final JobExecutionService listener = new JobExecutionService(new JobExecutionTxService(jobLogMapper, jobMapper));

    @BeforeAll
    static void initializeMybatisMetadata() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "job-listener-test"),
                JobEntity.class);
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "job-log-listener-test"),
                JobLogEntity.class);
    }

    @AfterEach
    void clearTraceId() {
        TraceIdUtil.clear();
    }

    @Test
    void pausedJobSkipsRacingCronButAllowsManualExecution() throws Exception {
        var snapshot = new JobExecutionSnapshotVO();
        snapshot.setJobId(1L);
        snapshot.setStatus("PAUSED");
        when(jobMapper.selectExecutionSnapshot(1L)).thenReturn(snapshot);
        when(jobLogMapper.insert(any(JobLogEntity.class))).thenAnswer(invocation -> {
            JobLogEntity entity = invocation.getArgument(0);
            entity.setId(10L);
            return 1;
        });
        var context = mock(JobExecutionContext.class);
        when(context.getScheduler()).thenReturn(mock(Scheduler.class));
        var detail = JobBuilder.newJob(ManagedJobDispatcher.class)
                .usingJobData(ManagedJobIdentity.JOB_ID_KEY, "1").build();
        when(context.getJobDetail()).thenReturn(detail);
        when(context.getTrigger()).thenReturn(mock(CronTrigger.class));
        listener.jobToBeExecuted(context);
        verify(context).put(ManagedJobDispatcher.SKIP_PAUSED, true);
        when(context.get(ManagedJobDispatcher.SKIP_PAUSED)).thenReturn(true);
        new ManagedJobDispatcher(null, null).execute(context);
        verify(context, never()).getMergedJobDataMap();
        listener.jobWasExecuted(context, null);
        var record = ArgumentCaptor.forClass(JobLogEntity.class);
        verify(jobLogMapper).insert(record.capture());
        verify(jobMapper).startRuntime(record.getValue());
        assertEquals("SKIPPED", record.getValue().getStatus());
        assertNotNull(record.getValue().getEndTime());
        assertNull(TraceIdUtil.getTraceId());

        var manual = mock(JobExecutionContext.class);
        when(manual.getJobDetail()).thenReturn(detail);
        when(manual.getScheduler()).thenReturn(mock(Scheduler.class));
        when(manual.getTrigger()).thenReturn(mock(SimpleTrigger.class));
        listener.jobToBeExecuted(manual);
        verify(manual, never()).put(ManagedJobDispatcher.SKIP_PAUSED, true);
        verify(manual).put(eq("__jobExecutionKey__"), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void executionGetsIndependentTraceIdAndFailureIsRecorded(boolean wrapped) throws org.quartz.SchedulerException {
        JobExecutionContext context = mock(JobExecutionContext.class);
        when(context.getJobDetail()).thenReturn(JobBuilder.newJob(CleanTempFileJob.class)
                .withIdentity(ManagedJobIdentity.jobKey(1L))
                .usingJobData(ManagedJobIdentity.JOB_ID_KEY, "1")
                .build());
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.getSchedulerInstanceId()).thenReturn("instance-a");
        when(context.getScheduler()).thenReturn(scheduler);
        when(context.getFireInstanceId()).thenReturn("fire-1");
        JobExecutionSnapshotVO job = new JobExecutionSnapshotVO();
        job.setJobId(1L);
        job.setJobName("任务名称");
        job.setDomainId(4L);
        job.setDomainName("系统领域");
        job.setAppId(31L);
        job.setAppName("基础管理");
        when(jobMapper.selectExecutionSnapshot(1L)).thenReturn(job);
        when(jobLogMapper.insert(any(JobLogEntity.class))).thenAnswer(invocation -> {
            JobLogEntity entity = invocation.getArgument(0);
            entity.setId(10L);
            return 1;
        });
        when(jobLogMapper.update(any(JobLogEntity.class), any())).thenReturn(1);

        listener.jobToBeExecuted(context);

        ArgumentCaptor<JobLogEntity> captor = ArgumentCaptor.forClass(JobLogEntity.class);
        verify(jobLogMapper).insert(captor.capture());
        JobLogEntity logEntity = captor.getValue();
        assertEquals("任务名称", logEntity.getJobName());
        assertEquals(4L, logEntity.getDomainId());
        assertEquals("系统领域", logEntity.getDomainName());
        assertEquals(31L, logEntity.getAppId());
        assertEquals("基础管理", logEntity.getAppName());
        assertNotNull(logEntity.getTraceId());
        assertTrue(logEntity.getTraceId().startsWith("job-"));
        assertEquals(logEntity.getTraceId(), TraceIdUtil.getTraceId());
        assertEquals(0, logEntity.getStartTime().getNano() % 1000);
        var executionKey = ArgumentCaptor.forClass(Object.class);
        verify(context).put(eq("__jobExecutionKey__"), executionKey.capture());
        when(context.get("__jobExecutionKey__")).thenReturn(executionKey.getValue());

        var failure = wrapped ? new JobExecutionException(new IllegalStateException("private-job-error")) : new JobExecutionException("execution failed");
        listener.jobWasExecuted(context, failure);

        var where = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(jobLogMapper).update(captor.capture(), where.capture());
        verify(jobMapper).finishRuntime(1L, 10L, logEntity.getStartTime(), captor.getValue());
        assertEquals("FAILED", captor.getValue().getStatus());
        assertEquals(wrapped ? "任务执行异常: java.lang.IllegalStateException" : "execution failed", captor.getValue().getErrorMessage());
        assertNull(captor.getValue().getStartTime());
        assertNull(TraceIdUtil.getTraceId());
        assertTrue(where.getValue().getSqlSegment().contains("start_time ="));
        assertTrue(where.getValue().getParamNameValuePairs().containsValue(logEntity.getStartTime()));
        assertTrue(where.getValue().getParamNameValuePairs().containsValue(10L));
        assertTrue(where.getValue().getParamNameValuePairs().containsValue("RUNNING"));
    }

    @Test
    void unknownWriteReusesOriginalPartitionAndCannotOverwriteSettledExecution() throws Exception {
        var context = mock(JobExecutionContext.class);
        when(context.getJobDetail()).thenReturn(JobBuilder.newJob(ManagedJobDispatcher.class)
                .usingJobData(ManagedJobIdentity.JOB_ID_KEY, "1").build());
        when(context.getScheduler()).thenReturn(mock(Scheduler.class));
        when(jobMapper.selectExecutionSnapshot(1L)).thenReturn(new JobExecutionSnapshotVO());
        when(jobLogMapper.insert(any(JobLogEntity.class))).thenAnswer(invocation -> {
            JobLogEntity entity = invocation.getArgument(0);
            entity.setId(11L);
            return 1;
        });
        listener.jobToBeExecuted(context);
        var executionKey = ArgumentCaptor.forClass(Object.class);
        verify(context).put(eq("__jobExecutionKey__"), executionKey.capture());
        when(context.get("__jobExecutionKey__")).thenReturn(executionKey.getValue());
        when(jobLogMapper.update(any(JobLogEntity.class), any())).thenThrow(new IllegalStateException("private-write-failure")).thenReturn(1);

        listener.jobWasExecuted(context, null);

        var updates = ArgumentCaptor.forClass(JobLogEntity.class);
        var where = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(jobLogMapper, times(2)).update(updates.capture(), where.capture());
        assertEquals("SUCCESS", updates.getAllValues().getFirst().getStatus());
        assertEquals("UNKNOWN", updates.getValue().getStatus());
        assertEquals("任务结果落库失败: java.lang.IllegalStateException", updates.getValue().getErrorMessage());
        assertNull(TraceIdUtil.getTraceId());
        for (var condition : where.getAllValues()) {
            assertTrue(condition.getSqlSegment().contains("start_time ="));
            assertTrue(condition.getParamNameValuePairs().containsValue(11L));
            assertTrue(condition.getParamNameValuePairs().containsValue("RUNNING"));
        }
        assertEquals(where.getAllValues().getFirst().getParamNameValuePairs(), where.getValue().getParamNameValuePairs());
    }

    @Test
    void missingManagedIdOrDeletedTaskRejectsExecutionWithoutCreatingLog() {
        JobExecutionContext context = mock(JobExecutionContext.class);
        when(context.getScheduler()).thenReturn(mock(Scheduler.class));
        when(context.getJobDetail()).thenReturn(JobBuilder.newJob(CleanTempFileJob.class).build());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> listener.jobToBeExecuted(context));
        when(context.getJobDetail()).thenReturn(JobBuilder.newJob(CleanTempFileJob.class)
                .usingJobData(ManagedJobIdentity.JOB_ID_KEY, "1").build());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> listener.jobToBeExecuted(context));
        verify(jobMapper).selectExecutionSnapshot(1L);
        org.mockito.Mockito.verifyNoInteractions(jobLogMapper);
        assertNull(TraceIdUtil.getTraceId());
    }
}
