package sm.domain.sys.openapi.runtime.service;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenApiNonceServiceTests {
    @Test
    void movingManagementPagesPreservesTheExistingNonceWindow() {
        var template = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(values);
        // 部署切换前后须共享同一个防重放窗口，物理键不跟随管理应用编码变化。
        when(values.setIfAbsent("sys:base:openapi:nonce:client:request", "1", Duration.ofMinutes(10)))
                .thenReturn(true, false);
        var service = new OpenApiNonceService(template);
        service.consume("client", "request");
        assertThrows(BizException.class, () -> service.consume("client", "request"));
    }
}
