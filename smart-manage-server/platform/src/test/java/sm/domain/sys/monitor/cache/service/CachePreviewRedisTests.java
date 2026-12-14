package sm.domain.sys.monitor.cache.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import sm.domain.sys.monitor.cache.model.vo.CacheEntryVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 Redis 回复经过 Lettuce 解码后才能发现通用命令返回类型不匹配。 */
@EnabledIfSystemProperty(named = "smartManage.testRedisPort", matches = "[0-9]+")
class CachePreviewRedisTests {
    private static final String PREFIX = "sm:verify:" + UUID.randomUUID() + ":";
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
                    PREFIX + "zset", PREFIX + "stream"));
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
}
