package sm.domain.sys.monitor.loginlog.service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证完整登录标识在当前基线的在线、默认和归档分区中均能保留。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class LoginLogIdentifierPostgresTests {
    @Test
    void baselinePreservesFullIdentifiersAcrossOnlineDefaultAndArchivedPartitions() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"),
                System.getProperty("smartManage.testDbPassword"))) {
            try (Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery("SELECT current_database()")) {
                assertTrue(result.next());
                assertTrue(result.getString(1).startsWith("smart_manage_verify_"), "只允许在空库验证的临时库测试日志分区");
            }
            connection.setAutoCommit(false);
            try {
                // 所有结构调整和数据均在同一事务中回滚，避免影响其他 PostgreSQL 验证。
                try (Statement statement = connection.createStatement()) {
                    statement.execute("CREATE TABLE IF NOT EXISTS public.t_sys_login_log_p202601 PARTITION OF public.t_sys_login_log FOR VALUES FROM ('2026-01-01') TO ('2026-02-01')");
                    statement.execute("CREATE TABLE IF NOT EXISTS public.t_sys_login_log_p202602 PARTITION OF public.t_sys_login_log FOR VALUES FROM ('2026-02-01') TO ('2026-03-01')");
                }
                archivePartition(connection, "t_sys_login_log_p202601", "2026-01-01", "2026-02-01");
                insertLog(connection, "t_sys_login_log", -9_600_001L, "existing-user", LocalDateTime.parse("2026-02-10T12:00:00"));
                insertLog(connection, "t_sys_login_log_history", -9_600_002L, "old@example.com", LocalDateTime.parse("2026-01-10T12:00:00"));

                assertIdentifier(connection, "t_sys_login_log", -9_600_001L, "existing-user");
                assertIdentifier(connection, "t_sys_login_log_history", -9_600_002L, "old@example.com");
                assertAllPartitionWidths(connection);
                String email = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(61);
                assertEquals(254, email.length());
                insertLog(connection, "t_sys_login_log", -9_600_003L, email, LocalDateTime.parse("2026-02-11T12:00:00"));
                insertLog(connection, "t_sys_login_log", -9_600_004L, email, LocalDateTime.parse("1901-01-11T12:00:00"));
                insertLog(connection, "t_sys_login_log_history", -9_600_005L, email, LocalDateTime.parse("2026-01-11T12:00:00"));
                assertIdentifier(connection, "t_sys_login_log", -9_600_003L, email);
                assertIdentifier(connection, "t_sys_login_log_default", -9_600_004L, email);
                assertIdentifier(connection, "t_sys_login_log_history", -9_600_005L, email);

                archivePartition(connection, "t_sys_login_log_p202602", "2026-02-01", "2026-03-01");

                assertIdentifier(connection, "t_sys_login_log_history", -9_600_001L, "existing-user");
                assertIdentifier(connection, "t_sys_login_log_history", -9_600_003L, email);
            } finally {
                connection.rollback();
            }
        }
    }

    private void archivePartition(Connection connection, String partitionName, String startDate, String endDate) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE public.t_sys_login_log DETACH PARTITION public." + partitionName);
            statement.execute("ALTER TABLE public.t_sys_login_log_history ATTACH PARTITION public." + partitionName
                    + " FOR VALUES FROM ('" + startDate + "') TO ('" + endDate + "')");
        }
    }

    private void insertLog(Connection connection, String tableName, long logId, String identifier, LocalDateTime createTime) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO public." + tableName + " (id, username, event_type, success, create_time) VALUES (?, ?, 'LOGIN_FAILURE', false, ?)")) {
            statement.setLong(1, logId);
            statement.setString(2, identifier);
            statement.setObject(3, createTime);
            assertEquals(1, statement.executeUpdate());
        }
    }

    private void assertIdentifier(Connection connection, String tableName, long logId, String expectedIdentifier) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT username FROM public." + tableName + " WHERE id = ?")) {
            statement.setLong(1, logId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(expectedIdentifier, result.getString("username"));
            }
        }
    }

    private void assertAllPartitionWidths(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("""
                        SELECT count(*) AS mismatches
                        FROM (
                            SELECT relid FROM pg_partition_tree('public.t_sys_login_log'::regclass)
                            UNION ALL
                            SELECT relid FROM pg_partition_tree('public.t_sys_login_log_history'::regclass)
                        ) partitions
                        JOIN pg_attribute attribute ON attribute.attrelid = partitions.relid
                        WHERE attribute.attname = 'username' AND attribute.atttypmod <> 259
                        """)) {
            assertTrue(result.next());
            assertEquals(0, result.getInt("mismatches"));
        }
    }
}
