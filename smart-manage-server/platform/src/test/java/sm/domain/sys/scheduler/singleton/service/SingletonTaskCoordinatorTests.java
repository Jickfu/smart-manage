package sm.domain.sys.scheduler.singleton.service;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.util.ReflectionTestUtils;

import sm.domain.sys.scheduler.singleton.contract.SingletonTask;
import sm.domain.sys.scheduler.singleton.contract.SingletonTaskContext;
import sm.domain.sys.scheduler.singleton.contract.SingletonTaskDefinition;
import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(15)
class SingletonTaskCoordinatorTests {
    private final SingletonTask task = mock(SingletonTask.class);
    private final SingletonLease lease = mock(SingletonLease.class);
    private final SingletonTaskAccessor accessor = mock(SingletonTaskAccessor.class);
    private final SingletonTaskCoordinator coordinator;

    SingletonTaskCoordinatorTests() {
        when(task.definition()).thenReturn(new SingletonTaskDefinition("test:loop", "循环测试", "scheduler", "隔离测试", true, true, 8));
        coordinator = new SingletonTaskCoordinator(new SingletonTaskRegistry(List.of(task)), accessor, () -> {
            throw new AssertionError("隔离测试不应建立数据库连接");
        }, "node-a");
    }

    @Test
    void shutdownDuringClaimFinishesOwnershipWithoutStartingBusiness() throws Exception {
        coordinator.close();
        coordinator.execute(task, lease, "claimed-during-stop");
        verify(task, never()).run(any());
        verify(lease).finish(false, 8, null);
    }

    @Test
    void unexpectedReturnCancelsResourcesWithoutWaitingForNextHeartbeatAndSchedulesBackoff() throws Exception {
        var heartbeatStarted = new CountDownLatch(1);
        var cleanupStarted = new CountDownLatch(1);
        var cleanupTrace = new AtomicReference<String>();
        doAnswer(invocation -> {
            SingletonTaskContext context = invocation.getArgument(0);
            context.onCancel(() -> {
                cleanupTrace.set(TraceIdUtil.getTraceId());
                cleanupStarted.countDown();
            });
            assertTrue(heartbeatStarted.await(5, TimeUnit.SECONDS));
            return null;
        }).when(task).run(any());
        when(lease.heartbeat(anyString())).thenAnswer(invocation -> {
            heartbeatStarted.countDown();
            assertTrue(cleanupStarted.await(5, TimeUnit.SECONDS), "心跳尚未返回时，已结束的运行也应撤销资源");
            return true;
        });

        coordinator.execute(task, lease, "unexpected-return");
        assertEquals("unexpected-return", cleanupTrace.get());
        verify(lease).finish(true, 8, "UNEXPECTED_RETURN");
    }

    @Test
    void lostSessionInterruptsWorkerAndCleansUpWithoutCommittingOldRun() throws Exception {
        var registered = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var cleaned = new CountDownLatch(1);
        doAnswer(invocation -> {
            SingletonTaskContext context = invocation.getArgument(0);
            context.onCancel(cleaned::countDown);
            context.ready();
            registered.countDown();
            try {
                Thread.sleep(TimeUnit.SECONDS.toMillis(30));
            } catch (InterruptedException expected) {
                interrupted.countDown();
            }
            return null;
        }).when(task).run(any());
        when(lease.heartbeat(anyString())).thenAnswer(invocation -> {
            assertTrue(registered.await(5, TimeUnit.SECONDS));
            throw new SQLException("模拟持锁会话断开");
        });

        coordinator.execute(task, lease, "lost");
        assertEquals(0, interrupted.getCount());
        assertEquals(0, cleaned.getCount());
        verify(lease, never()).finish(anyBoolean(), anyInt(), any());
    }

    @Test
    void delayedHeartbeatCannotReactivateExpiredContext() {
        var context = new SingletonRunContext("test:loop", "expired", 2, accessor);
        // 推进到单调时钟期限之后，避免真实等待十秒。
        ReflectionTestUtils.setField(context, "validUntil", System.nanoTime() - 1);
        context.heartbeat();
        assertThrows(CancellationException.class, context::checkActive);
    }

    @Test
    void transactionGuardRechecksCancellationAfterLockWait() {
        var context = new SingletonRunContext("test:loop", "cancelled", 3, accessor);
        doAnswer(invocation -> {
            context.cancel();
            return null;
        }).when(accessor).guard("test:loop", "cancelled", 3);
        assertThrows(CancellationException.class, context::guardTransaction);
    }
}
