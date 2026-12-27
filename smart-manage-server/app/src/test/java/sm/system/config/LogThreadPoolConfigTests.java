package sm.system.config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.context.LifecycleAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindingPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogThreadPoolConfigTests {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(context -> ConfigurationPropertiesBindingPostProcessor.register(
                    (BeanDefinitionRegistry) context.getBeanFactory()))
            .withUserConfiguration(LogThreadPoolConfig.class, TraceIdTaskDecorator.class, LifecycleAutoConfiguration.class)
            .withPropertyValues(
                    "smart-manage.system.log.core-pool-size=10",
                    "smart-manage.system.log.max-pool-size=20",
                    "smart-manage.system.log.queue-capacity=1000",
                    "smart-manage.system.log.keep-alive-seconds=60",
                    "smart-manage.system.log.thread-name-prefix=biz-log-");

    @AfterEach
    void releaseTrace() {
        TraceIdUtil.clear();
    }

    @Test
    void saturatedPoolRunsInlineAndRestoresTheCallerTraceButShutdownRejectsNewLogs() {
        contextRunner.withPropertyValues(
                "smart-manage.system.log.core-pool-size=1",
                "smart-manage.system.log.max-pool-size=1",
                "smart-manage.system.log.queue-capacity=0")
                .run(context -> {
                    var pool = context.getBean(ThreadPoolTaskExecutor.class);
                    var entered = new CountDownLatch(1);
                    var release = new CountDownLatch(1);
                    TraceIdUtil.setTraceId("worker");
                    var worker = pool.submit(() -> {
                        entered.countDown();
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                        return MDC.get(TraceIdUtil.TRACE_ID_STRING);
                    });
                    try {
                        assertTrue(entered.await(5, TimeUnit.SECONDS));
                        TraceIdUtil.setTraceId("caller");
                        Thread caller = Thread.currentThread();
                        assertThrows(IllegalStateException.class, () -> pool.execute(() -> {
                            assertEquals(caller, Thread.currentThread());
                            assertEquals("caller", TraceIdUtil.getTraceId());
                            TraceIdUtil.setTraceId("nested");
                            throw new IllegalStateException("任务失败");
                        }));
                        assertEquals("caller", TraceIdUtil.getTraceId());
                        assertEquals("caller", MDC.get(TraceIdUtil.TRACE_ID_STRING));
                    } finally {
                        release.countDown();
                    }
                    assertEquals("worker", worker.get(5, TimeUnit.SECONDS));
                    pool.shutdown();
                    assertThrows(TaskRejectedException.class, () -> pool.execute(() -> {
                    }));
                });
    }

    @Test
    void bindsSystemLogPropertiesBeforeInitializingExecutor() {
        contextRunner.run(context -> {
            assertNull(context.getStartupFailure());
            ThreadPoolTaskExecutor taskExecutor = context.getBean("logTaskExecutor", ThreadPoolTaskExecutor.class);
            assertEquals(10, taskExecutor.getCorePoolSize());
            assertEquals(20, taskExecutor.getMaxPoolSize());
            assertEquals(1000, taskExecutor.getQueueCapacity());
            assertEquals(60, taskExecutor.getKeepAliveSeconds());
            assertEquals("biz-log-", taskExecutor.getThreadNamePrefix());
        });
    }
}
