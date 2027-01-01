package sm.domain.sys.development.common;

import org.springframework.jdbc.core.JdbcTemplate;

/** 发布先取得请求与业务资源锁，最后锁定物理表。各入口从第一把锁开始限制等待，不改变连接池中的会话设置。 */
public final class PublicationLimits {
    public static final String LOCK_MESSAGE = "发布资源正在使用，请稍后重新预检";

    private PublicationLimits() {
    }

    public static void limitLockWait(JdbcTemplate jdbc) {
        jdbc.execute("SET LOCAL lock_timeout = '3s'");
    }
}
