package sm.system.concurrent;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PostgresDistributedMutexPostgresTests {
    @Test
    void failedUnlockDoesNotReturnALockedSessionToThePool() throws SQLException {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        assertTrue(new JdbcTemplate(source).queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
        String key = UUID.randomUUID().toString();
        var alternate = new PostgresDistributedMutex(source);
        try (var pool = new DruidDataSource()) {
            pool.setUrl(source.getUrl());
            pool.setUsername(source.getUsername());
            pool.setPassword(source.getPassword());
            pool.setMaxActive(1);
            pool.setMaxWait(3000);
            // 真实连接持有会话锁，仅模拟显式解锁语句失败。竞争者使用独立的物理连接。
            Connection session = spy(pool.getConnection());
            DataSource participant = mock(DataSource.class);
            when(participant.getConnection()).thenReturn(session);
            try (var handle = new PostgresDistributedMutex(participant).acquire("mutex-test", key)) {
                assertThrows(DistributedMutexBusyException.class, () -> alternate.acquire("mutex-test", key));
                doThrow(new SQLException("模拟解锁失败")).when(session).prepareStatement("SELECT pg_advisory_unlock(?)");
            }
            try (var handle = alternate.acquire("mutex-test", key)) {
                assertThrows(DistributedMutexBusyException.class, () -> new PostgresDistributedMutex(pool).acquire("mutex-test", key));
            }
        }
    }
}
