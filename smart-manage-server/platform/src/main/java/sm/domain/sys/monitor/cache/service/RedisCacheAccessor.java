package sm.domain.sys.monitor.cache.service;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisPipelineException;
import org.springframework.data.redis.connection.lettuce.LettuceConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.constant.BaseCacheDefinition;
import sm.domain.sys.monitor.cache.model.vo.CacheEntryVO;
import sm.domain.sys.monitor.cache.model.vo.CacheRuntimeVO;
import sm.domain.sys.monitor.cache.model.vo.CacheValueVO;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/** 缓存模块内部的 Redis 原始访问器，不作为公开业务入口。 */
@Component
@Slf4j
class RedisCacheAccessor {
    private static final String MONITOR_INDEX_KEY = MonitorInstanceRegistry.INDEX_KEY;
    private static final String MONITOR_INSTANCE_PREFIX = MonitorInstanceRegistry.INSTANCE_KEY_PREFIX;
    private static final int DELETE_LIMIT = 100;
    private static final ScanOptions PREVIEW_SCAN = ScanOptions.scanOptions().count(CachePreview.MAX_ITEMS).build();
    private static final Pattern SENSITIVE_FIELD = Pattern.compile(
            "(?i)(\\\"(?:password|token|secret|privateKey|captcha|credential)\\\"\\s*:\\s*)\\\"[^\\\"]*\\\"");
    private static final List<String> SENSITIVE_KEY_MARKERS = List.of(
            "satoken", "sa-token", "smtoken", "sp:login", "session", "captcha", "password-change", "ticket",
            "user-info", "credential", "secret", "private-key");

    private static final int PIPELINE_KEY_LIMIT = 100;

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
                    .database(database).collectedAt(LocalDateTime.now(BusinessTime.ZONE)).build();
        });
    }

    boolean exists(String key) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }

    /** 只扫描缓存目录登记的受控前缀，禁止退化为全库扫描。 */
    List<String> scanKeys(Collection<BaseCacheDefinition> definitions) {
        return redisTemplate.execute((RedisCallback<List<String>>) connection -> {
            LinkedHashSet<String> visited = new LinkedHashSet<>();
            for (BaseCacheDefinition definition : definitions) {
                String fixedKey = definition.fixedPhysicalKey();
                if (fixedKey != null) {
                    if (Boolean.TRUE.equals(connection.exists(bytes(fixedKey)))) {
                        visited.add(fixedKey);
                    }
                    continue;
                }
                // COUNT 仅是每批提示，记录完整游标成本。禁止记录用户标识、物理键或内容。
                long start = System.nanoTime();
                long returned = 0;
                try (Cursor<byte[]> cursor = connection.scan(
                        ScanOptions.scanOptions().match(definition.name() + "*").count(200).build())) {
                    while (cursor.hasNext()) {
                        visited.add(new String(cursor.next(), StandardCharsets.UTF_8));
                        returned++;
                    }
                } finally {
                    log.info("浏览应用缓存前缀 cache={} returned={} elapsedMs={}", definition.name(), returned,
                            (System.nanoTime() - start) / 1_000_000);
                }
            }
            return List.copyOf(visited);
        });
    }

    /** 应用实例注册通过稳定索引派生具体 Key，无需扫描 Redis DB。 */
    List<String> monitorInstanceKeys() {
        return redisTemplate.execute((RedisCallback<List<String>>) connection -> {
            LinkedHashSet<String> keys = new LinkedHashSet<>();
            keys.add(MONITOR_INDEX_KEY);
            var instanceIds = connection.zSetCommands().zRange(bytes(MONITOR_INDEX_KEY), 0, -1);
            if (instanceIds != null) {
                instanceIds.forEach(instanceId -> keys.add(MONITOR_INSTANCE_PREFIX + text(instanceId)));
            }
            // 注册索引可能晚于心跳 Key 过期，分页前必须剔除失效成员，保证列表总数准确。
            List<String> existing = new ArrayList<>();
            List<String> candidates = List.copyOf(keys);
            for (int offset = 0; offset < candidates.size(); offset += PIPELINE_KEY_LIMIT) {
                List<String> batch = candidates.subList(offset, Math.min(offset + PIPELINE_KEY_LIMIT, candidates.size()));
                List<Object> replies = pipeline(connection, () -> {
                    for (String key : batch) {
                        connection.exists(bytes(key));
                    }
                });
                for (int index = 0; index < batch.size(); index++) {
                    if (Boolean.TRUE.equals(replies.get(index))) {
                        existing.add(batch.get(index));
                    }
                }
            }
            return existing;
        });
    }

    /** 仅对筛选、排序后的当前页读取元信息，扫描后过期的键保留 Redis 的 -2 语义。 */
    void loadMetadata(List<CacheEntryVO> page) {
        if (page.isEmpty()) {
            return;
        }
        redisTemplate.execute((RedisCallback<Void>) connection -> {
            if (connection instanceof LettuceConnection lettuce) {
                for (int offset = 0; offset < page.size(); offset += PIPELINE_KEY_LIMIT) {
                    loadMetadataBatch(lettuce, page.subList(offset, Math.min(offset + PIPELINE_KEY_LIMIT, page.size())));
                }
                return null;
            }
            // 其他驱动的原生命令回复类型各异，保留原有同步读取路径。
            for (CacheEntryVO entry : page) {
                byte[] keyBytes = bytes(entry.getKey());
                applyMetadata(entry, connection.type(keyBytes), connection.ttl(keyBytes), readMemoryUsage(connection, keyBytes));
            }
            return null;
        }, true);
    }

    private void loadMetadataBatch(LettuceConnection connection, List<CacheEntryVO> batch) {
        // 固定本批命令布局，避免并发请求在管道执行期间关闭 MEMORY 造成回包错位。
        boolean includeMemory = memoryUsageSupported;
        List<Object> replies;
        try {
            replies = pipeline(connection, () -> {
                for (CacheEntryVO entry : batch) {
                    byte[] key = bytes(entry.getKey());
                    connection.type(key);
                    connection.ttl(key);
                    if (includeMemory) {
                        // MEMORY USAGE 返回整数或空值，默认的字节串解码器无法处理整数回复。
                        connection.execute("MEMORY", new IntegerOutput<>(ByteArrayCodec.INSTANCE), bytes("USAGE"), key);
                    }
                }
            });
        } catch (RedisPipelineException exception) {
            // Lettuce 将管道内各命令的异常放回对应位置。只能忽略明确不支持 MEMORY 的槽位。
            if (!includeMemory || exception.getPipelineResult().size() != batch.size() * 3) {
                throw exception;
            }
            replies = new ArrayList<>(exception.getPipelineResult());
            boolean unsupported = false;
            for (int index = 0; index < replies.size(); index++) {
                if (replies.get(index) instanceof Exception failure) {
                    if (index % 3 != 2 || !unsupportedMemory(failure)) {
                        throw exception;
                    }
                    replies.set(index, null);
                    unsupported = true;
                }
            }
            if (!unsupported) {
                throw exception;
            }
            memoryUsageSupported = false;
        }
        int position = 0;
        for (CacheEntryVO entry : batch) {
            DataType type = (DataType) replies.get(position++);
            Long ttl = (Long) replies.get(position++);
            Long memory = includeMemory ? (Long) replies.get(position++) : null;
            applyMetadata(entry, type, ttl, memory);
        }
    }

    private static void applyMetadata(CacheEntryVO entry, DataType type, Long ttl, Long memory) {
        entry.setType(type == null ? "unknown" : type.code());
        entry.setTtl(ttl == null ? -2 : ttl);
        entry.setMemoryBytes(memory);
    }

    /** 使用当前连接的原始回复，保留 Lettuce 对 MEMORY 的显式整数解码。 */
    private static List<Object> pipeline(RedisConnection connection, Runnable commands) {
        connection.openPipeline();
        try {
            commands.run();
            return connection.closePipeline();
        } finally {
            if (connection.isPipelined()) {
                connection.closePipeline();
            }
        }
    }

    /** 只允许注册索引实际列出的实例，不能将相同命名空间的所有者键或运行快照交给通用预览。 */
    byte[] registeredHeartbeat(String key) {
        if (key == null || !key.startsWith(MONITOR_INSTANCE_PREFIX) || key.length() > 1024) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不允许查看未登记的 Redis Key");
        }
        String instanceId = key.substring(MONITOR_INSTANCE_PREFIX.length());
        if (instanceId.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "实例标识不能为空");
        }
        return redisTemplate.execute((RedisCallback<byte[]>) connection -> {
            if (connection.zSetCommands().zScore(bytes(MONITOR_INDEX_KEY), bytes(instanceId)) == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "实例未登记或已离线");
            }
            byte[] data = connection.stringCommands().getRange(bytes(key), 0, CachePreview.MAX_BYTES - 1L);
            if (data == null || data.length == 0) {
                throw new BizException(ResultEnum.NOT_FOUND, "实例心跳已过期");
            }
            return data;
        });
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
        if (keys == null || keys.isEmpty() || keys.size() > DELETE_LIMIT) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单次只能删除 1 至 100 个 Redis Key");
        }
        Long deleted = redisTemplate.delete(keys);
        return deleted == null ? 0 : deleted;
    }

    void clear(BaseCacheDefinition definition) {
        String fixedKey = definition.fixedPhysicalKey();
        if (fixedKey != null) {
            delete(List.of(fixedKey));
            return;
        }
        redisTemplate.execute((RedisCallback<Void>) connection -> {
            try (Cursor<byte[]> cursor = connection.scan(
                    ScanOptions.scanOptions().match(definition.name() + "*").count(500).build())) {
                List<byte[]> batch = new ArrayList<>(DELETE_LIMIT);
                while (cursor.hasNext()) {
                    byte[] key = cursor.next();
                    if (!definition.ownsKey(text(key))) {
                        continue;
                    }
                    batch.add(key);
                    if (batch.size() == DELETE_LIMIT) {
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
        if (MONITOR_INDEX_KEY.equals(key) && dataType != DataType.ZSET) {
            throw new BizException(ResultEnum.PARAM_ERROR, "实例注册索引类型不正确");
        }
        String type = dataType.code();
        CachePreview preview = new CachePreview();
        boolean truncated;
        switch (type) {
            case "string" -> {
                var strings = connection.stringCommands();
                Long length = strings.strLen(keyBytes);
                byte[] value = strings.getRange(keyBytes, 0, CachePreview.MAX_BYTES - 1L);
                truncated = length != null && length > CachePreview.MAX_BYTES;
                addValue(preview, null, value, null, truncated);
            }
            case "hash" -> {
                // SCAN 的 COUNT 只是提示，紧凑编码可能一次返回整个集合，必须在消费游标时限量。
                try (var cursor = connection.hashCommands().hScan(keyBytes, PREVIEW_SCAN)) {
                    while (!preview.full() && cursor.hasNext()) {
                        var field = cursor.next();
                        addValue(preview, fieldName(field.getKey()), field.getValue(), null, false);
                    }
                    truncated = cursor.hasNext();
                }
            }
            case "list" -> {
                var lists = connection.listCommands();
                var values = lists.lRange(keyBytes, 0, CachePreview.MAX_ITEMS - 1);
                int position = 0;
                for (byte[] value : values) {
                    if (preview.full()) {
                        break;
                    }
                    addValue(preview, String.valueOf(position++), value, null, false);
                }
                truncated = position < values.size() || lists.lLen(keyBytes) > CachePreview.MAX_ITEMS;
            }
            case "set" -> {
                try (var cursor = connection.setCommands().sScan(keyBytes, PREVIEW_SCAN)) {
                    while (!preview.full() && cursor.hasNext()) {
                        addValue(preview, null, cursor.next(), null, false);
                    }
                    truncated = cursor.hasNext();
                }
            }
            case "zset" -> {
                var sortedSets = connection.zSetCommands();
                var tuples = sortedSets.zRangeWithScores(keyBytes, 0, CachePreview.MAX_ITEMS - 1);
                for (var tuple : tuples) {
                    if (preview.full()) {
                        break;
                    }
                    addValue(preview, null, tuple.getValue(), tuple.getScore(), false);
                }
                truncated = preview.size() < tuples.size() || sortedSets.zCard(keyBytes) > CachePreview.MAX_ITEMS;
            }
            case "stream" -> {
                var streams = connection.streamCommands();
                var records = streams.xRange(keyBytes, Range.unbounded(), Limit.limit().count(CachePreview.MAX_ITEMS));
                for (var record : records) {
                    if (preview.full()) {
                        break;
                    }
                    addStreamRecord(preview, record.getId().getValue(), record.getValue());
                }
                truncated = preview.size() < records.size() || streams.xLen(keyBytes) > CachePreview.MAX_ITEMS;
            }
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "暂不支持查看 " + type + " 类型的 Value");
        }
        return preview.result(key, type, truncated);
    }

    private void addValue(CachePreview preview, String name, byte[] value, Double score, boolean partial) {
        DecodedValue decoded = decode(value, partial);
        preview.add(name, decoded.value(), score, decoded.base64());
        if (value != null && value.length > CachePreview.MAX_BYTES) {
            preview.markTruncated();
        }
    }

    private DecodedValue decode(byte[] value, boolean partial) {
        if (value == null) {
            return new DecodedValue(null, false);
        }
        // 集合命令可能返回大成员，解码和 Base64 转换前先限长，避免再次按完整成员大小分配内存。
        if (value.length > CachePreview.MAX_BYTES) {
            value = Arrays.copyOf(value, CachePreview.MAX_BYTES);
            partial = true;
        }
        // GETRANGE 可能在多字节字符中间结束。仅在明确截断时丢弃不完整的尾字符。
        var decoder = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        CharBuffer output = CharBuffer.allocate(value.length);
        if (decoder.decode(ByteBuffer.wrap(value), output, !partial).isError()) {
            return new DecodedValue(Base64.getEncoder().encodeToString(value), true);
        }
        String text = output.flip().toString();
        return new DecodedValue(SENSITIVE_FIELD.matcher(text).replaceAll("$1\"******\""), false);
    }

    private static String fieldName(byte[] name) {
        // 多保留一个最长 UTF-8 字符，让共享额度能够识别名称本身超长的情况。
        return new String(name, 0, Math.min(name.length, CachePreview.MAX_BYTES + 4), StandardCharsets.UTF_8);
    }

    private void addStreamRecord(CachePreview preview, String id, Map<byte[], byte[]> fields) {
        StringBuilder builder = new StringBuilder("{");
        boolean truncated = false;
        for (var field : fields.entrySet()) {
            if (builder.length() > 1) {
                builder.append(", ");
            }
            builder.append(fieldName(field.getKey())).append(": ")
                    .append(decode(field.getValue(), false).value());
            if (builder.length() > CachePreview.MAX_BYTES || field.getValue().length > CachePreview.MAX_BYTES) {
                truncated = true;
                break;
            }
        }
        preview.add(id, builder.append('}').toString(), null, false);
        if (truncated) {
            preview.markTruncated();
        }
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
            return (Long) connection.execute("MEMORY", bytes("USAGE"), keyBytes);
        } catch (RedisSystemException exception) {
            if (!unsupportedMemory(exception)) {
                throw exception;
            }
            memoryUsageSupported = false;
            return null;
        }
    }

    private static boolean unsupportedMemory(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.toLowerCase(Locale.ROOT).contains("unknown command")
                    && message.toLowerCase(Locale.ROOT).contains("memory")) {
                return true;
            }
        }
        return false;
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
