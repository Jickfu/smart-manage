package sm.system.config;

import java.util.concurrent.RejectedExecutionException;

import lombok.Data;
import org.springframework.boot.autoconfigure.context.LifecycleProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * 日志线程池配置
 *
 * @author Chekfu
 */
@Component
@Data
@ConfigurationProperties(prefix = "smart-manage.system.log")
public class LogThreadPoolConfig {
    private final TraceIdTaskDecorator traceIdTaskDecorator;

    private int corePoolSize;
    private int maxPoolSize;
    private int queueCapacity;
    private int keepAliveSeconds;
    private String threadNamePrefix;

    @Bean
    public ThreadPoolTaskExecutor logTaskExecutor(LifecycleProperties lifecycle) {
        ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();
        // 设置核心线程数
        taskExecutor.setCorePoolSize(corePoolSize);
        // 设置最大线程数
        taskExecutor.setMaxPoolSize(maxPoolSize);
        // 设置队列容量
        taskExecutor.setQueueCapacity(queueCapacity);
        // 设置线程活跃时间（秒）
        taskExecutor.setKeepAliveSeconds(keepAliveSeconds);
        // 设置默认线程名称
        taskExecutor.setThreadNamePrefix(threadNamePrefix);
        // 显式传播 Trace ID，并在线程复用前恢复上下文。
        taskExecutor.setTaskDecorator(traceIdTaskDecorator);
        // 饱和时仍由提交线程执行；关闭后显式拒绝，让日志入口记录丢弃诊断。
        taskExecutor.setRejectedExecutionHandler((task, executor) -> {
            if (executor.isShutdown()) {
                throw new RejectedExecutionException("日志线程池已关闭");
            }
            task.run();
        });
        // 按应用已有的停机预算等待已接收的写入，避免容器先销毁后续依赖。
        taskExecutor.setWaitForTasksToCompleteOnShutdown(true);
        taskExecutor.setAwaitTerminationMillis(lifecycle.getTimeoutPerShutdownPhase().toMillis());
        return taskExecutor;
    }
}
