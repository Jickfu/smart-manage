package sm.domain.sys.monitor.cache.service;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import io.lettuce.core.output.IntegerOutput;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisZSetCommands;
import org.springframework.data.redis.connection.lettuce.LettuceConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;

import sm.domain.sys.monitor.cache.model.vo.CacheEntryVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisCacheAccessorTests {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final RedisCacheAccessor accessor = new RedisCacheAccessor(redisTemplate);

    @Test
    void sensitiveAuthenticationValueMustNeverBeReturned() {
        BizException exception = assertThrows(BizException.class,
                () -> accessor.value("satoken:login:token-session:secret"));

        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), exception.getCode());
    }

    @Test
    void applicationTokenNamespaceMustNeverBeReturned() {
        BizException exception = assertThrows(BizException.class,
                () -> accessor.value("smtoken:login:last-active:secret"));

        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), exception.getCode());
    }

    @Test
    void deleteMustKeepBatchBounded() {
        when(redisTemplate.delete(List.of("example"))).thenReturn(1L);

        assertEquals(1L, accessor.delete(List.of("example")));
    }

    @Test
    void deleteMustRejectOversizedBatchAtServiceBoundary() {
        List<String> keys = IntStream.rangeClosed(1, 101).mapToObj(index -> "key-" + index).toList();

        assertThrows(BizException.class, () -> accessor.delete(keys));
    }

    @Test
    @SuppressWarnings("unchecked")
    void memoryUsageDecodesIntegerWithoutSuppressingOtherFailures() {
        LettuceConnection connection = mock(LettuceConnection.class);
        when(redisTemplate.execute(any(RedisCallback.class), eq(true)))
                .thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        when(connection.execute(eq("MEMORY"), any(IntegerOutput.class), any(byte[][].class)))
                .thenAnswer(invocation -> {
                    IntegerOutput<?, ?> output = invocation.getArgument(1);
                    output.set(128L);
                    return output.get();
                })
                .thenThrow(new RedisSystemException("connection failed", null));
        var entry = CacheEntryVO.builder().key("cache1").build();
        accessor.loadMetadata(List.of(entry));
        assertEquals(128L, entry.getMemoryBytes());
        assertThrows(RedisSystemException.class, () -> accessor.loadMetadata(List.of(entry)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void monitorInstanceIndexMustBeReadAsRawStringBytes() {
        RedisConnection connection = mock(RedisConnection.class);
        RedisZSetCommands zSetCommands = mock(RedisZSetCommands.class);
        when(redisTemplate.execute(any(RedisCallback.class))).thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        when(connection.zSetCommands()).thenReturn(zSetCommands);
        when(zSetCommands.zRange(any(byte[].class), any(Long.class), any(Long.class)))
                .thenReturn(Set.of("instance1".getBytes()));
        when(connection.exists("sm:monitor:instances".getBytes())).thenReturn(true);
        when(connection.exists("sm:monitor:instance:instance1".getBytes())).thenReturn(true);
        assertEquals(List.of("sm:monitor:instances", "sm:monitor:instance:instance1"), accessor.monitorInstanceKeys());

        when(connection.exists("sm:monitor:instance:instance1".getBytes())).thenReturn(false);
        assertEquals(List.of("sm:monitor:instances"), accessor.monitorInstanceKeys());
    }

    @Test
    @SuppressWarnings("unchecked")
    void scanDeduplicatesWithoutLoadingMetadataAndPageHandlesExpiryAndUnsupportedMemory() {
        RedisConnection connection = mock(RedisConnection.class);
        when(redisTemplate.execute(any(RedisCallback.class))).thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        when(redisTemplate.execute(any(RedisCallback.class), eq(true))).thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        Cursor<byte[]> cursor = mock(Cursor.class);
        when(connection.scan(any(ScanOptions.class))).thenReturn(cursor);
        when(cursor.hasNext()).thenReturn(true, true, true, false);
        when(cursor.next()).thenReturn("cache1".getBytes(), "cache1".getBytes(), "cache2".getBytes());

        assertEquals(List.of("cache1", "cache2"), accessor.scanKeys(List.of("cache")));
        verify(connection, never()).type(any(byte[].class));
        verify(connection, never()).ttl(any(byte[].class));
        verify(connection, never()).execute(eq("MEMORY"), any(byte[][].class));
        when(connection.type(any(byte[].class))).thenReturn(DataType.STRING, DataType.NONE);
        when(connection.ttl(any(byte[].class))).thenReturn(60L, -2L);
        when(connection.execute(eq("MEMORY"), any(byte[][].class)))
                .thenThrow(new RedisSystemException("ERR unknown command 'MEMORY'", null));
        var live = CacheEntryVO.builder().key("cache1").build();
        var expired = CacheEntryVO.builder().key("cache2").build();
        accessor.loadMetadata(List.of(live, expired));

        assertEquals("string", live.getType());
        assertEquals(60L, live.getTtl());
        assertNull(live.getMemoryBytes());
        assertEquals("none", expired.getType());
        assertEquals(-2L, expired.getTtl());
        verify(connection).execute(eq("MEMORY"), any(byte[][].class));
    }
}
