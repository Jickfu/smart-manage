package sm.domain.sys.base.login.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** 登录领域需要的 Redis 原子操作，使用 Lua 兼容不支持 GETDEL 的 Redis 版本。 */
@Component
@RequiredArgsConstructor
class LoginRedisAccessor {
    private static final DefaultRedisScript<String> GET_AND_DELETE_SCRIPT = new DefaultRedisScript<>(
            "local value = redis.call('GET', KEYS[1]); "
                    + "if value then redis.call('DEL', KEYS[1]); end; "
                    + "return value;",
            String.class);
    // 递增和设置过期时间不可分开。仅给新键及历史遗留的无期限计数补上窗口，已有窗口不续期。
    private static final DefaultRedisScript<Long> INCREMENT_WITH_WINDOW_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if redis.call('TTL', KEYS[1]) == -1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public String getAndDelete(String key) {
        return redisTemplate.execute(GET_AND_DELETE_SCRIPT, List.of(key));
    }

    public Long incrementWithWindow(String key, long windowSeconds) {
        return redisTemplate.execute(INCREMENT_WITH_WINDOW_SCRIPT, List.of(key), Long.toString(windowSeconds));
    }
}
