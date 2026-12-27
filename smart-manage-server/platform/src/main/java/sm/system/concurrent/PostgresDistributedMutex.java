package sm.system.concurrent;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.sql.DataSource;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** PostgreSQL 会话级 advisory lock；连接断开时数据库自动释放锁。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostgresDistributedMutex implements DistributedMutex {
    private final DataSource dataSource;

    @Override
    public LockHandle acquire(String namespace, String key) {
        if (key == null || key.isBlank()) {
            return () -> {
            };
        }
        String qualifiedKey = namespace + ":" + key;
        long lockId = lockId(qualifiedKey);
        Connection connection = null;
        try {
            connection = dataSource.getConnection();
            boolean acquired;
            try (PreparedStatement statement = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
                statement.setLong(1, lockId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    if (!resultSet.next()) {
                        throw new SQLException("数据库未返回互斥锁结果");
                    }
                    acquired = resultSet.getBoolean(1);
                }
            }
            if (!acquired) {
                closeQuietly(connection);
                throw new DistributedMutexBusyException(qualifiedKey);
            }
            return new AdvisoryLockHandle(connection, lockId);
        } catch (SQLException exception) {
            abortSession(connection);
            closeQuietly(connection);
            throw new IllegalStateException("获取分布式互斥锁失败: " + qualifiedKey, exception);
        }
    }

    private long lockId(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest).getLong();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", exception);
        }
    }

    /** 获取结果不明或解锁失败时不能只归还池连接，否则后续借用者可能继承会话锁。 */
    private static void abortSession(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.abort(Runnable::run);
        } catch (SQLException exception) {
            log.error("终止互斥锁会话失败，SQLState={}", exception.getSQLState());
        }
    }

    private static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // 不覆盖原始异常。
        }
    }

    private static final class AdvisoryLockHandle implements LockHandle {
        private final Connection connection;
        private final long lockId;
        private boolean closed;

        private AdvisoryLockHandle(Connection connection, long lockId) {
            this.connection = connection;
            this.lockId = lockId;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                statement.setLong(1, lockId);
                statement.execute();
            } catch (SQLException exception) {
                log.warn("互斥锁显式解锁失败，终止数据库会话，SQLState={}", exception.getSQLState());
                abortSession(connection);
            } finally {
                closeQuietly(connection);
            }
        }
    }
}
