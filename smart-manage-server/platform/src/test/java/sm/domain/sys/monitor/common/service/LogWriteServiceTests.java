package sm.domain.sys.monitor.common.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import sm.domain.sys.monitor.loginlog.constant.LoginEventType;
import sm.domain.sys.monitor.loginlog.mapper.LoginLogMapper;
import sm.domain.sys.monitor.loginlog.model.entity.LoginLogEntity;
import sm.domain.sys.monitor.operatelog.mapper.OperateLogMapper;
import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LogWriteServiceTests {
    private final LoginLogMapper loginLogMapper = mock(LoginLogMapper.class);
    private final LogWriteService service = new LogWriteService(
            new sm.domain.sys.monitor.loginlog.service.LoginLogPersistenceService(loginLogMapper),
            new sm.domain.sys.monitor.operatelog.service.OperateLogPersistenceService(
                    mock(OperateLogMapper.class)));

    @AfterEach
    void clearTraceId() {
        TraceIdUtil.clear();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void rejectedAndFailedWritesDoNotChangeBusinessResultOrExposePersistenceDetails(CapturedOutput output) {
        var executor = mock(ThreadPoolTaskExecutor.class);
        ReflectionTestUtils.setField(service, "logTaskExecutor", executor);
        TraceIdUtil.setTraceId("trace-log-write");
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).doThrow(new TaskRejectedException("private-rejection-detail")).when(executor).execute(any(Runnable.class));
        doThrow(new IllegalStateException("private-persistence-detail")).when(loginLogMapper).insert(any(LoginLogEntity.class));

        service.writeLogin(new LoginLogEntity());
        service.writeLogin(new LoginLogEntity());

        verify(loginLogMapper).insert(any(LoginLogEntity.class));
        assertTrue(output.getAll().contains("trace-log-write"));
        assertTrue(output.getAll().contains("IllegalStateException"));
        assertTrue(output.getAll().contains("TaskRejectedException"));
        assertFalse(output.getAll().contains("private-"));
    }

    @Test
    void loginFailureCapturesTraceAndTruncatesRequestMetadata() {
        TraceIdUtil.setTraceId("trace-failure");
        String oversizedUserAgent = "a".repeat(1100);

        service.writeLoginFailed("administrator", "用户名或密码错误", "127.0.0.1", oversizedUserAgent);

        ArgumentCaptor<LoginLogEntity> captor = ArgumentCaptor.forClass(LoginLogEntity.class);
        verify(loginLogMapper).insert(captor.capture());
        LoginLogEntity entity = captor.getValue();
        assertEquals(LoginEventType.LOGIN_FAILURE.name(), entity.getEventType());
        assertEquals(false, entity.getSuccess());
        assertEquals("trace-failure", entity.getTraceId());
        assertEquals(1024, entity.getUserAgent().length());
    }

    @Test
    void loginFailurePreservesFullLengthEmailIdentifier() {
        String email = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(61);

        service.writeLoginFailed(email, "用户名或密码错误", "127.0.0.1", null);

        ArgumentCaptor<LoginLogEntity> captor = ArgumentCaptor.forClass(LoginLogEntity.class);
        verify(loginLogMapper).insert(captor.capture());
        assertEquals(254, email.length());
        assertEquals(email, captor.getValue().getUsername());
    }

    @Test
    void loginIdentifierIsStillBoundedByDatabaseColumnLength() {
        String identifier = "a".repeat(256);

        service.writeLoginFailed(identifier, "用户名或密码错误", "127.0.0.1", null);

        ArgumentCaptor<LoginLogEntity> captor = ArgumentCaptor.forClass(LoginLogEntity.class);
        verify(loginLogMapper).insert(captor.capture());
        assertEquals(identifier.substring(0, 255), captor.getValue().getUsername());
    }
}
