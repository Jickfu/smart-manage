package sm.domain.sys.monitor.cache.service;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.output.IntegerOutput;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.monitor.cache.model.vo.CacheEntryVO;
import sm.domain.sys.monitor.cache.model.vo.CacheRuntimeVO;
import sm.domain.sys.monitor.cache.model.vo.CacheValueItemVO;
import sm.domain.sys.monitor.cache.model.vo.CacheValueVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 缓存模块内部的 Redis 原始访问器，不作为公开业务入口。 */
@Component
class RedisCacheAccessor {
    private static final int VALUE_ITEM_LIMIT = 100;
    private static final ScanOptions PREVIEW_SCAN = ScanOptions.scanOptions().count(VALUE_ITEM_LIMIT).build();
    private static final int STRING_BYTE_LIMIT = 64 * 1024;
    private static final Pattern SENSITIVE_FIELD = Pattern.compile(
            "(?i)(\\\"(?:password|token|secret|privateKey|captcha|credential)\\\"\\s*:\\s*)\\\"[^\\\"]*\\\"");
    private static final List<String> SENSITIVE_KEY_MARKERS = List.of(
            "satoken", "sa-token", "smtoken", "sp:login", "session", "captcha", "password-change", "ticket",
            "user-info", "credential", "secret", "private-key");

    private final StringRedisTemplate redisTemplate;
    private volatile boolean memoryUsageSupported = true;

    @Value("${spring.data.redis.database:0}")
    private int database;

    RedisCacheAccessor(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    CacheRuntimeVO runtime() {
        return redisTemplate.execute((RedisCallback<CacheRuntimeVO>) connection -> {
            Properties info = connection.info();
            long hits = longProperty(info, "keyspace_hits");
            long misses = longProperty(info, "keyspace_misses");
            long requests = hits + misses;
            Long dbSize = connection.dbSize();
            return CacheRuntimeVO.builder()
                    .available(true)
                    .version(property(info, "redis_version", "-"))
                    .uptimeSeconds(longProperty(info, "uptime_in_seconds"))
                    .usedMemoryBytes(longProperty(info, "used_memory"))
                    .usedMemoryDisplay(property(info, "used_memory_human", "-"))
                    .maxMemoryBytes(longProperty(info, "maxmemory"))
                    .connectedClients((int) longProperty(info, "connected_clients"))
                    .dbSize(dbSize == null ? 0 : dbSize)
                    .keyspaceHits(hits).keyspaceMisses(misses)
                    .hitRate(requests == 0 ? null : (double) hits / requests)
                    .database(database).collectedAt(LocalDateTime.now()).build();
        });
    }

    /** 只扫描缓存目录登记的受控前缀，禁止退化为全库扫描。 */
    List<String> scanKeys(Collection<String> prefixes) {
        return redisTemplate.execute((RedisCallback<List<String>>) connection -> {
            LinkedHashSet<String> visited = new LinkedHashSet<>();
            for (String prefix : prefixes) {
                try (Cursor<byte[]> cursor = connection.scan(
                        ScanOptions.scanOptions().match(prefix + "*").count(200).build())) {
                    while (cursor.hasNext()) {
                        visited.add(new String(cursor.next(), StandardCharsets.UTF_8));
                    }
                }
            }
            return List.copyOf(visited);
        });
    }

    /** 应用实例注册通过稳定索引派生具体 Key，无需扫描 Redis DB。 */
    List<String> monitorInstanceKeys() {
        String indexKey = "sm:monitor:instances";
        return redisTemplate.execute((RedisCallback<List<String>>) connection -> {
            LinkedHashSet<String> keys = new LinkedHashSet<>();
            keys.add(indexKey);
            var instanceIds = connection.zSetCommands().zRange(bytes(indexKey), 0, -1);
            if (instanceIds != null) {
                instanceIds.forEach(instanceId -> keys.add("sm:monitor:instance:" + text(instanceId)));
            }
            // 注册索引可能晚于心跳 Key 过期，分页前必须剔除失效成员，保证列表总数准确。
            List<String> existing = new ArrayList<>();
            for (String key : keys) {
                if (Boolean.TRUE.equals(connection.exists(bytes(key)))) {
                    existing.add(key);
                }
            }
            return existing;
        });
    }

    /** 仅对筛选、排序后的当前页读取元信息，扫描后过期的键保留 Redis 的 -2 语义。 */
    void loadMetadata(List<CacheEntryVO> page) {
        redisTemplate.execute((RedisCallback<Void>) connection -> {
            for (CacheEntryVO entry : page) {
                byte[] keyBytes = bytes(entry.getKey());
                DataType dataType = connection.type(keyBytes);
                Long ttl = connection.ttl(keyBytes);
                entry.setType(dataType == null ? "unknown" : dataType.code());
                entry.setTtl(ttl == null ? -2 : ttl);
                entry.setMemoryBytes(readMemoryUsage(connection, keyBytes));
            }
            return null;
        }, true);
    }

    CacheValueVO value(String key) {
        if (key == null || key.isBlank() || key.length() > 1024) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Redis Key 格式不正确");
        }
        if (isSensitiveKey(key)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "安全敏感 Key 不允许查看 Value");
        }
        return redisTemplate.execute((RedisCallback<CacheValueVO>) connection -> readValue(connection, key));
    }

    long delete(List<String> keys) {
        if (keys == null || keys.isEmpty() || keys.size() > 100) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单次只能删除 1 至 100 个 Redis Key");
        }
        Long deleted = redisTemplate.delete(keys);
        return deleted == null ? 0 : deleted;
    }

    void clearByPrefix(String cacheName) {
        redisTemplate.execute((RedisCallback<Void>) connection -> {
            try (Cursor<byte[]> cursor = connection.scan(
                    ScanOptions.scanOptions().match(cacheName + "*").count(500).build())) {
                List<byte[]> batch = new ArrayList<>(500);
                while (cursor.hasNext()) {
                    batch.add(cursor.next());
                    if (batch.size() == 500) {
                        connection.del(batch.toArray(byte[][]::new));
                        batch.clear();
                    }
                }
                if (!batch.isEmpty()) {
                    connection.del(batch.toArray(byte[][]::new));
                }
            }
            return null;
        });
    }

    private CacheValueVO readValue(RedisConnection connection, String key) {
        byte[] keyBytes = bytes(key);
        DataType dataType = connection.type(keyBytes);
        if (dataType == null || dataType == DataType.NONE) {
            throw new BizException(ResultEnum.NOT_FOUND, "Redis Key 不存在");
        }
        String type = dataType.code();
        List<CacheValueItemVO> items = new ArrayList<>();
        boolean truncated;
        switch (type) {
            case "string" -> {
                Long length = connection.stringCommands().strLen(keyBytes);
                byte[] value = connection.stringCommands().getRange(keyBytes, 0, STRING_BYTE_LIMIT - 1L);
                items.add(valueItem(null, value, null));
                truncated = length != null && length > STRING_BYTE_LIMIT;
            }
            case "hash" -> {
                // SCAN 的 COUNT 只是提示，紧凑编码可能一次返回整个集合，必须在消费游标时限量。
                try (var cursor = connection.hashCommands().hScan(keyBytes, PREVIEW_SCAN)) {
                    while (items.size() < VALUE_ITEM_LIMIT && cursor.hasNext()) {
                        var field = cursor.next();
                        items.add(valueItem(text(field.getKey()), field.getValue(), null));
                    }
                    truncated = cursor.hasNext();
                }
            }
            case "list" -> {
                var lists = connection.listCommands();
                for (byte[] value : lists.lRange(keyBytes, 0, VALUE_ITEM_LIMIT - 1)) {
                    items.add(valueItem(String.valueOf(items.size()), value, null));
                }
                truncated = lists.lLen(keyBytes) > VALUE_ITEM_LIMIT;
            }
            case "set" -> {
                try (var cursor = connection.setCommands().sScan(keyBytes, PREVIEW_SCAN)) {
                    while (items.size() < VALUE_ITEM_LIMIT && cursor.hasNext()) {
                        items.add(valueItem(null, cursor.next(), null));
                    }
                    truncated = cursor.hasNext();
                }
            }
            case "zset" -> {
                var sortedSets = connection.zSetCommands();
                for (var tuple : sortedSets.zRangeWithScores(keyBytes, 0, VALUE_ITEM_LIMIT - 1)) {
                    items.add(valueItem(null, tuple.getValue(), tuple.getScore()));
                }
                truncated = sortedSets.zCard(keyBytes) > VALUE_ITEM_LIMIT;
            }
            case "stream" -> {
                var streams = connection.streamCommands();
                for (var record : streams.xRange(keyBytes, Range.unbounded(), Limit.limit().count(VALUE_ITEM_LIMIT))) {
                    items.add(CacheValueItemVO.builder().name(record.getId().getValue())
                            .value(streamFields(record.getValue())).base64(false).build());
                }
                truncated = streams.xLen(keyBytes) > VALUE_ITEM_LIMIT;
            }
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "暂不支持查看 " + type + " 类型的 Value");
        }
        return CacheValueVO.builder().key(key).type(type).truncated(truncated).items(items).build();
    }

    private CacheValueItemVO valueItem(String name, byte[] value, Double score) {
        DecodedValue decoded = decode(value);
        return CacheValueItemVO.builder().name(name).value(decoded.value()).score(score).base64(decoded.base64()).build();
    }

    private DecodedValue decode(byte[] value) {
        if (value == null) {
            return new DecodedValue(null, false);
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(value)).toString();
            return new DecodedValue(SENSITIVE_FIELD.matcher(text).replaceAll("$1\"******\""), false);
        } catch (CharacterCodingException exception) {
            return new DecodedValue(Base64.getEncoder().encodeToString(value), true);
        }
    }

    private String streamFields(Map<byte[], byte[]> fields) {
        StringBuilder builder = new StringBuilder("{");
        for (var field : fields.entrySet()) {
            if (builder.length() > 1) {
                builder.append(", ");
            }
            builder.append(text(field.getKey())).append(": ")
                    .append(decode(field.getValue()).value());
        }
        return builder.append('}').toString();
    }

    private boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(Locale.ROOT);
        return SENSITIVE_KEY_MARKERS.stream().anyMatch(normalized::contains);
    }

    private Long readMemoryUsage(RedisConnection connection, byte[] keyBytes) {
        if (!memoryUsageSupported) {
            return null;
        }
        try {
            // MEMORY USAGE 返回整数或空值。Lettuce 默认按字节串解码，需通过未代理的连接指定整数输出。
            if (connection instanceof LettuceConnection lettuce) {
                return (Long) lettuce.execute("MEMORY", new IntegerOutput<>(ByteArrayCodec.INSTANCE), bytes("USAGE"), keyBytes);
            }
            return (Long) connection.execute("MEMORY", bytes("USAGE"), keyBytes);
        } catch (RedisSystemException exception) {
            Throwable current = exception;
            while (current != null) {
                String message = current.getMessage();
                if (message != null && message.toLowerCase(Locale.ROOT).contains("unknown command")
                        && message.toLowerCase(Locale.ROOT).contains("memory")) {
                    memoryUsageSupported = false;
                    return null;
                }
                current = current.getCause();
            }
            throw exception;
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] value) {
        return new String(value, StandardCharsets.UTF_8);
    }

    private static String property(Properties properties, String name, String defaultValue) {
        return properties == null ? defaultValue : properties.getProperty(name, defaultValue);
    }

    private static long longProperty(Properties properties, String name) {
        return Long.parseLong(property(properties, name, "0"));
    }

    private record DecodedValue(String value, boolean base64) {
    }

}
