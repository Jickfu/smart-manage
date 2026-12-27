package sm.domain.sys.monitor.thread.service;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThreadDiagnosticAccessorTests {
    private final ThreadDiagnosticAccessor accessor = new ThreadDiagnosticAccessor();

    ThreadDiagnosticAccessorTests() {
        ReflectionTestUtils.setField(accessor, "instanceId", "test-instance");
    }

    @Test
    void listReturnsCurrentPlatformThreadsWithoutStacks() {
        var result = accessor.list();

        assertEquals("test-instance", result.getInstanceId());
        assertFalse(result.getThreads().isEmpty());
        assertTrue(result.getThreads().stream().allMatch(thread -> thread.getStackTrace().isEmpty()));
    }

    @Test
    void detailReturnsCurrentThreadStack() {
        var result = accessor.detail(Thread.currentThread().threadId(), 32);

        assertEquals(1, result.getThreads().size());
        assertEquals(Thread.currentThread().threadId(), result.getThreads().getFirst().getId());
        assertFalse(result.getThreads().getFirst().getStackTrace().isEmpty());
    }

    @Test
    void missingThreadIsAnUnavailableResource() {
        var failure = assertThrows(BizException.class, () -> accessor.detail(Long.MAX_VALUE, 32));
        assertEquals(ResultEnum.NOT_FOUND.getCode(), failure.getCode());
    }

    @Test
    void hotSamplingReturnsBoundedThreadListWithStacks() {
        var result = accessor.hot(200, 3, 16);

        assertTrue(result.getSampleMillis() >= 200);
        assertTrue(result.getThreads().size() <= 3);
        assertTrue(result.getThreads().stream().allMatch(thread -> thread.getCpuUsage() != null));
    }

    @Test
    void invalidLiveDetailNeverReachesRoutingOrJvm() {
        var service = new ThreadDiagnosticService(null, null, null);
        var startup = java.util.UUID.randomUUID();
        for (int depth : java.util.List.of(0, 257)) {
            assertThrows(BizException.class, () -> service.detail("instance", startup, 1, depth));
            assertThrows(BizException.class, () -> service.localDetail(startup, 1, depth));
        }
        assertThrows(BizException.class, () -> service.detail("instance", startup, 0, 128));
        assertThrows(BizException.class, () -> service.localDetail(startup, -1, 128));
    }
}
