package sm.domain.sys.monitor.cache.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import io.lettuce.core.output.IntegerOutput;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisPipelineException;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.connection.RedisZSetCommands;
import org.springframework.data.redis.connection.lettuce.LettuceConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheName;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
    @SuppressWarnings("unchecked")
    void heartbeatRequiresAnIndexedLiveInstanceBeforeReadingTheValue() {
        for (String key : List.of("sm:monitor:instance-owner:demo", "sm:monitor:snapshot:demo", "sm:monitor:instance:")) {
            assertThrows(BizException.class, () -> accessor.registeredHeartbeat(key));
        }
        verifyNoInteractions(redisTemplate);
        var connection = mock(RedisConnection.class);
        var index = mock(RedisZSetCommands.class);
        var strings = mock(RedisStringCommands.class);
        when(redisTemplate.execute(any(RedisCallback.class)))
                .thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        when(connection.zSetCommands()).thenReturn(index);
        when(connection.stringCommands()).thenReturn(strings);
        when(index.zScore("sm:monitor:instances".getBytes(), "demo".getBytes())).thenReturn(null, 1.0);
        String key = "sm:monitor:instance:demo";
        assertThrows(BizException.class, () -> accessor.registeredHeartbeat(key));
        verifyNoInteractions(strings);
        when(strings.getRange(key.getBytes(), 0, 65535)).thenReturn(new byte[0]);
        assertThrows(BizException.class, () -> accessor.registeredHeartbeat(key));
        verify(strings).getRange(key.getBytes(), 0, 65535);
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

    @SuppressWarnings("unchecked")
    private LettuceConnection lettuceConnection() {
        LettuceConnection connection = mock(LettuceConnection.class);
        when(redisTemplate.execute(any(RedisCallback.class), eq(true)))
                .thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        return connection;
    }

    @Test
    void memoryUsageDecodesIntegerWithoutSuppressingOtherFailures() {
        LettuceConnection connection = lettuceConnection();
        when(connection.closePipeline()).thenReturn(List.of(DataType.STRING, 60L, 128L));
        when(connection.execute(eq("MEMORY"), any(IntegerOutput.class), any(byte[][].class)))
                .thenReturn(null)
                .thenThrow(new RedisSystemException("connection failed", null));
        var entry = CacheEntryVO.builder().key("cache1").build();
        accessor.loadMetadata(List.of(entry));
        assertEquals(128L, entry.getMemoryBytes());
        assertThrows(RedisSystemException.class, () -> accessor.loadMetadata(List.of(entry)));
    }

    @Test
    void metadataIsPipelinedInBatchesOfAtMostOneHundredKeys() {
        LettuceConnection connection = lettuceConnection();
        List<Object> replies = new ArrayList<>();
        for (long index = 0; index < 100; index++) {
            replies.addAll(List.of(DataType.STRING, index, index + 1000));
        }
        when(connection.closePipeline()).thenReturn(replies).thenReturn(List.of(DataType.LIST, -1L, 250L));
        var entries = IntStream.rangeClosed(1, 101).mapToObj(index -> CacheEntryVO.builder().key("key-" + index).build()).toList();

        accessor.loadMetadata(entries);

        verify(connection, times(2)).openPipeline();
        verify(connection, times(2)).closePipeline();
        verify(connection, times(101)).execute(eq("MEMORY"), any(IntegerOutput.class), any(byte[][].class));
        assertEquals(99L, entries.get(99).getTtl());
        assertEquals(1099L, entries.get(99).getMemoryBytes());
        assertEquals("list", entries.getLast().getType());
        assertEquals(-1L, entries.getLast().getTtl());
        assertEquals(250L, entries.getLast().getMemoryBytes());
    }

    @Test
    void unsupportedMemoryKeepsTypeAndTtlAndSkipsMemoryOnLaterPipelines() {
        LettuceConnection connection = lettuceConnection();
        var unknown = new IllegalStateException("ERR unknown command 'MEMORY'");
        when(connection.closePipeline())
                .thenThrow(new RedisPipelineException(unknown, List.of(DataType.STRING, 60L, unknown, DataType.NONE, -2L, unknown)))
                .thenReturn(List.of(DataType.HASH, 12L));
        var live = CacheEntryVO.builder().key("cache1").build();
        var expired = CacheEntryVO.builder().key("cache2").build();
        accessor.loadMetadata(List.of(live, expired));
        assertEquals(60L, live.getTtl());
        assertNull(live.getMemoryBytes());
        assertEquals(-2L, expired.getTtl());
        assertNull(expired.getMemoryBytes());
        accessor.loadMetadata(List.of(live));
        assertEquals("hash", live.getType());
        assertEquals(12L, live.getTtl());
        verify(connection, times(2)).execute(eq("MEMORY"), any(IntegerOutput.class), any(byte[][].class));
    }

    @Test
    void unsupportedMemoryCannotHideAnotherPipelineError() {
        LettuceConnection connection = lettuceConnection();
        var unknown = new IllegalStateException("ERR unknown command 'MEMORY'");
        var denied = new IllegalStateException("NOPERM TTL");
        when(connection.closePipeline())
                .thenThrow(new RedisPipelineException(unknown, List.of(DataType.STRING, 60L, unknown, DataType.NONE, denied, unknown)))
                .thenThrow(new RedisPipelineException(new RedisSystemException("connection failed", null)));
        var entries = List.of(CacheEntryVO.builder().key("cache1").build(), CacheEntryVO.builder().key("cache2").build());
        assertThrows(RedisPipelineException.class, () -> accessor.loadMetadata(entries));
        assertThrows(RedisPipelineException.class, () -> accessor.loadMetadata(entries));
        verify(connection, times(4)).execute(eq("MEMORY"), any(IntegerOutput.class), any(byte[][].class));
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
        when(connection.closePipeline()).thenReturn(List.of(true, true)).thenReturn(List.of(true, false));
        assertEquals(List.of("sm:monitor:instances", "sm:monitor:instance:instance1"), accessor.monitorInstanceKeys());
        assertEquals(List.of("sm:monitor:instances"), accessor.monitorInstanceKeys());
        verify(connection, times(2)).openPipeline();
        verify(connection, times(2)).exists("sm:monitor:instances".getBytes());
        verify(connection, times(2)).exists("sm:monitor:instance:instance1".getBytes());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fixedSnapshotLookupAndClearUseOnlyTheRegisteredKey() {
        var connection = mock(RedisConnection.class);
        when(redisTemplate.execute(any(RedisCallback.class)))
                .thenAnswer(invocation -> ((RedisCallback<Object>) invocation.getArgument(0)).doInRedis(connection));
        String key = BaseCacheName.SYS_PARAM + BaseCacheName.ALL_KEY;
        when(connection.exists(key.getBytes())).thenReturn(true, false);

        assertEquals(List.of(key), accessor.scanKeys(List.of(BaseCacheCatalog.SYS_PARAM)));
        assertEquals(List.of(), accessor.scanKeys(List.of(BaseCacheCatalog.SYS_PARAM)));
        accessor.clear(BaseCacheCatalog.SYS_PARAM);

        verify(connection, times(2)).exists(key.getBytes());
        verify(connection, never()).scan(any(ScanOptions.class));
        verify(redisTemplate).delete(List.of(key));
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

        assertEquals(List.of("cache1", "cache2"), accessor.scanKeys(List.of(BaseCacheCatalog.USER_INFO)));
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
