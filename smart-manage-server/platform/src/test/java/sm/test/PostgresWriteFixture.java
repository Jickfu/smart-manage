package sm.test;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/** 使用验证库的真实事务、行锁和版本插件，按用例显式注册 Mapper。 */
public class PostgresWriteFixture {
    private final MybatisConfiguration configuration = new MybatisConfiguration();
    private final DriverManagerDataSource source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
            System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
    public final JdbcTemplate jdbc = new JdbcTemplate(source);
    public final TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));

    public PostgresWriteFixture(Class<?>... mapperTypes) {
        configuration.setMapUnderscoreToCamelCase(true);
        for (Class<?> mapperType : mapperTypes) {
            configuration.addMapper(mapperType);
        }
    }

    public SqlSessionTemplate session(String... mapperFiles) throws Exception {
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(configuration);
        factory.setDataSource(source);
        factory.setPlugins(plugins);
        if (mapperFiles.length > 0) {
            factory.setMapperLocations(java.util.Arrays.stream(mapperFiles)
                    .map(ClassPathResource::new).toArray(ClassPathResource[]::new));
        }
        return new SqlSessionTemplate(factory.getObject());
    }

    /** 先观察到第二个会话实际等待第一个事务，才提交第一个事务并验证第二个命令的结果。 */
    public void verifyContention(Runnable firstWrite, Runnable secondAssertion) throws Exception {
        verifyContention(firstWrite, secondAssertion, () -> {
        });
    }

    /** 等待关系成立后，在首个事务内检查已持有的锁，避免靠定时休眠推测加锁顺序。 */
    public void verifyContention(Runnable firstWrite, Runnable secondAssertion, Runnable whileBlocked) throws Exception {
        var waitingPid = new AtomicInteger();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var second = transaction.execute(status -> {
                firstWrite.run();
                var result = executor.submit(() -> transaction.executeWithoutResult(other -> {
                    jdbc.execute("SET LOCAL lock_timeout = '15s'");
                    waitingPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    secondAssertion.run();
                }));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (!result.isDone() && System.nanoTime() < deadline) {
                    if (waitingPid.get() > 0 && Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT pg_backend_pid() = ANY(pg_blocking_pids(?))", Boolean.class, waitingPid.get()))) {
                        whileBlocked.run();
                        return result;
                    }
                    java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
                }
                throw new AssertionError("第二个写事务未等待第一个事务的行锁");
            });
            second.get(15, TimeUnit.SECONDS);
        }
    }
}
