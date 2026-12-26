package sm.domain.sys.monitor.cache.service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheDefinition;
import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.monitor.cache.model.vo.CacheEntryVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 Redis 回复经过 Lettuce 解码后才能发现通用命令返回类型不匹配。 */
@EnabledIfSystemProperty(named = "smartManage.testRedisPort", matches = "[0-9]+")
class CachePreviewRedisTests {
    private static final String PREFIX = "sm:verify:" + UUID.randomUUID() + ":";
    private static final int MAX_BYTES = 64 * 1024;
    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate template;
    private static RedisCacheAccessor accessor;

    @BeforeAll
    static void start() {
        factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("smartManage.testRedisPort"));
        factory.afterPropertiesSet();
        template = new StringRedisTemplate(factory);
        accessor = new RedisCacheAccessor(template);
    }

    @AfterAll
    static void stop() {
        try {
            template.delete(List.of(PREFIX + "string", PREFIX + "hash", PREFIX + "set", PREFIX + "list",
                    PREFIX + "zset", PREFIX + "stream", PREFIX + "utf8", PREFIX + "shared",
                    PREFIX + "oversized", PREFIX + "binary"));
        } finally {
            factory.destroy();
        }
    }

    @Test
    void metadataReadsIntegerAndMissingKeyInOnePage() {
        var live = CacheEntryVO.builder().key(PREFIX + "string").build();
        var missing = CacheEntryVO.builder().key(PREFIX + "missing").build();
        template.opsForValue().set(live.getKey(), "sample");
        accessor.loadMetadata(List.of(live, missing));
        assertTrue(live.getMemoryBytes() > 0);
        assertEquals(-1L, live.getTtl());
        assertNull(missing.getMemoryBytes());
        assertEquals(-2L, missing.getTtl());
        assertEquals("sample", accessor.value(live.getKey()).getItems().getFirst().getValue());
    }

    @Test
    void metadataKeepsTypesAndNullableMemoryAlignedAcrossBatches() {
        String listKey = PREFIX + "metadata-list";
        String missingKey = PREFIX + "metadata-missing";
        try {
            template.opsForList().rightPush(listKey, "item");
            // 交错空回复与整数，跨过管道分批边界，验证驱动不会跳过 nil 造成后续位置错位。
            var entries = IntStream.range(0, 101)
                    .mapToObj(index -> CacheEntryVO.builder().key(index % 2 == 0 ? listKey : missingKey).build())
                    .toList();
            accessor.loadMetadata(entries);
            for (CacheEntryVO entry : entries) {
                if (entry.getKey().equals(listKey)) {
                    assertEquals("list", entry.getType());
                    assertEquals(-1L, entry.getTtl());
                    assertTrue(entry.getMemoryBytes() > 0);
                } else {
                    assertEquals("none", entry.getType());
                    assertEquals(-2L, entry.getTtl());
                    assertNull(entry.getMemoryBytes());
                }
            }
        } finally {
            template.delete(listKey);
        }
    }

    @Test
    void previewPreservesScoresAndStreamFields() {
        template.opsForZSet().add(PREFIX + "zset", "member", 12.5);
        var sorted = accessor.value(PREFIX + "zset");
        assertFalse(sorted.isTruncated());
        var member = sorted.getItems().getFirst();
        assertEquals("member", member.getValue());
        assertEquals(12.5, member.getScore());
        var id = template.opsForStream().add(PREFIX + "stream", Map.of("field", "内容"));
        var record = accessor.value(PREFIX + "stream").getItems().getFirst();
        assertEquals(id.getValue(), record.getName());
        assertEquals("{field: 内容}", record.getValue());
    }

    @Test
    void previewLimitsCollectionsEvenWhenScanReturnsMoreThanRequested() {
        Map<String, String> fields = new HashMap<>();
        for (int index = 0; index <= 100; index++) {
            fields.put(String.valueOf(index), "item");
        }
        template.opsForHash().putAll(PREFIX + "hash", fields);
        template.opsForSet().add(PREFIX + "set", fields.keySet().toArray(String[]::new));
        template.opsForList().rightPushAll(PREFIX + "list", fields.keySet());
        for (String kind : List.of("hash", "set", "list")) {
            var preview = accessor.value(PREFIX + kind);
            assertEquals(100, preview.getItems().size(), kind);
            assertTrue(preview.isTruncated(), kind);
        }
        template.opsForHash().delete(PREFIX + "hash", "100");
        assertFalse(accessor.value(PREFIX + "hash").isTruncated());
    }

    @Test
    void previewDropsOnlyIncompleteUtf8CharactersAtRangeBoundary() {
        String key = PREFIX + "utf8";
        String exact = "😀".repeat(MAX_BYTES / 4);
        template.opsForValue().set(key, exact);
        var complete = accessor.value(key);
        assertFalse(complete.isTruncated());
        assertEquals(exact, complete.getItems().getFirst().getValue());

        String prefix = "a".repeat(MAX_BYTES - 2);
        for (String tail : List.of("汉", "😀")) {
            template.opsForValue().set(key, prefix + tail);
            var preview = accessor.value(key);
            assertTrue(preview.isTruncated());
            var item = preview.getItems().getFirst();
            assertFalse(item.isBase64());
            assertEquals(prefix, item.getValue());
        }
    }

    @Test
    void listPreviewSharesUtf8BudgetAcrossNamesAndValues() {
        String key = PREFIX + "shared";
        String first = "汉".repeat(10_000);
        // 两个列表下标 0、1 各占一个字节。
        String second = "b".repeat(MAX_BYTES - first.getBytes(StandardCharsets.UTF_8).length - 2);
        template.opsForList().rightPushAll(key, first, second);
        var exact = accessor.value(key);
        assertFalse(exact.isTruncated());
        assertEquals(second, exact.getItems().get(1).getValue());

        template.opsForList().set(key, 1, second + "x");
        template.opsForList().rightPush(key, "later");
        var preview = accessor.value(key);
        assertTrue(preview.isTruncated());
        assertEquals(2, preview.getItems().size());
        assertEquals(first, preview.getItems().getFirst().getValue());
        assertEquals(second, preview.getItems().getLast().getValue());
    }

    @Test
    void oversizedHashMemberKeepsWholeCodePoints() {
        String key = PREFIX + "oversized";
        String expected = "😀".repeat((MAX_BYTES - 3) / 4);
        template.opsForHash().put(key, "名", expected + "😀尾");
        var preview = accessor.value(key);
        assertTrue(preview.isTruncated());
        var item = preview.getItems().getFirst();
        assertEquals("名", item.getName());
        assertEquals(expected, item.getValue());
    }

    @Test
    void binaryListPreviewKeepsWholeBase64GroupsAfterIndex() {
        String key = PREFIX + "binary";
        byte[] payload = new byte[MAX_BYTES + 1];
        payload[0] = (byte) 0xff;
        template.execute((RedisCallback<Long>) connection -> connection.listCommands().rPush(key.getBytes(StandardCharsets.UTF_8), payload));
        var preview = accessor.value(key);
        assertTrue(preview.isTruncated());
        var item = preview.getItems().getFirst();
        assertTrue(item.isBase64());
        int encodedLength = (MAX_BYTES - 1) / 4 * 4;
        assertEquals(Base64.getEncoder().encodeToString(payload).substring(0, encodedLength), item.getValue());
    }

    @Test
    void clearDeletesOnlyOwnedKeysAcrossFullAndPartialBatches() {
        var users = isolated(BaseCacheCatalog.USER_INFO);
        var options = isolated(BaseCacheCatalog.BASIC_DATA_OPTIONS);
        var parameters = isolated(BaseCacheCatalog.SYS_PARAM);
        String category = options.name() + "Dept*A";
        String snapshot = parameters.name() + BaseCacheName.ALL_KEY;
        var retained = List.of(users.name() + "-other", options.name() + "x".repeat(65), snapshot + ":backup",
                PREFIX + "smtoken:login:session:1", PREFIX + "sys:base:password-change:1", PREFIX + "sm:monitor:instances");
        Map<String, String> entries = new HashMap<>();
        for (int index = 0; index < 201; index++) {
            entries.put(users.name() + index, "delete");
        }
        entries.put(category, "category");
        entries.put(snapshot, "snapshot");
        retained.forEach(key -> entries.put(key, "keep"));
        try {
            template.opsForValue().multiSet(entries);
            accessor.clear(users);
            assertEquals(retained.size() + 2L, template.countExistingKeys(entries.keySet()));
            assertTrue(accessor.exists(category));
            assertFalse(accessor.exists(options.name() + "dept*a"));
            accessor.clear(options);
            assertFalse(accessor.exists(category));
            assertTrue(accessor.exists(snapshot));
            accessor.clear(parameters);
            assertFalse(accessor.exists(snapshot));
            assertEquals((long) retained.size(), template.countExistingKeys(retained));
        } finally {
            template.delete(entries.keySet());
        }
    }

    /** 复用真实目录的逻辑键规则，所有读写只触及本轮测试的随机前缀。 */
    private BaseCacheDefinition isolated(BaseCacheDefinition source) {
        return new BaseCacheDefinition(PREFIX + source.name(), source.displayName(), source.cacheType(), source.description(),
                source.expireSeconds(), source.sensitiveValue(), source.lookupType(), source.logicalKey());
    }
}
