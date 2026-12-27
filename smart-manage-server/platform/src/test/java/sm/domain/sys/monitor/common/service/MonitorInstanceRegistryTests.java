package sm.domain.sys.monitor.common.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MonitorInstanceRegistryTests {
    @Test
    @EnabledIfSystemProperty(named = "smartManage.testRedisPort", matches = "[0-9]+")
    void realRedisTakeoverClearsOldSnapshotsAndRejectsLatePublicationAndUnregister() {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("smartManage.testRedisPort"));
        factory.afterPropertiesSet();
        String node = "verify-" + UUID.randomUUID();
        var redis = new StringRedisTemplate(factory);
        var previous = registry(redis, node);
        var current = registry(redis, node);
        try {
            previous.registerWhenReady();
            var priorStartup = previous.require(node).getStartupId();
            previous.publishSnapshots(node, "old-host", "old-instance");
            assertThat(previous.readInstanceSnapshot(node, null)).isEqualTo("old-instance");
            assertThrows(BizException.class, current::registerWhenReady);
            // 模拟两个等寿命的租约键到期，但采样 TTL 仍有效。
            redis.delete(List.of(MonitorInstanceRegistry.INSTANCE_KEY_PREFIX + node, "sm:monitor:instance-owner:" + node));
            current.registerWhenReady();
            // 保持旧 JVM 存活，模拟旧进程仍收到负载均衡请求、或远端诊断命令在途时发生接管。
            var active = previous.require(node);
            assertThat(previous.isCurrent(active)).isFalse();
            assertThat(current.isCurrent(active)).isTrue();
            assertThat(previous.require(node, active.getStartupId()).getStartupId()).isEqualTo(active.getStartupId());
            assertThrows(BizException.class, () -> previous.require(node, priorStartup));
            current.checkCurrentStartup(active.getStartupId());
            assertThat(previous.listOnline()).filteredOn(item -> node.equals(item.getInstanceId()))
                    .extracting(item -> item.isCurrent()).containsExactly(false);
            assertThat(current.readInstanceSnapshot(node, null)).isNull();
            assertThat(redis.hasKey(MonitorInstanceRegistry.hostSourceKey(node, node))).isFalse();
            current.publishSnapshots(node, "new-host", "new-instance");
            previous.publishSnapshots(node, "late-host", "late-instance");
            assertThat(previous.monitoringSuspended()).isTrue();
            assertThrows(BizException.class, () -> previous.checkCurrentStartup(priorStartup));
            previous.unregister();
            assertThat(current.readInstanceSnapshot(node, priorStartup)).isNull();
            assertThat(current.readInstanceSnapshot(node, current.require(node).getStartupId())).isEqualTo("new-instance");
            assertThat(redis.opsForValue().get(MonitorInstanceRegistry.hostSourceKey(node, node))).isEqualTo("new-host");
            assertThat(current.listOnline()).extracting(instance -> instance.getInstanceId()).contains(node);
            current.unregister();
            assertThat(current.hasRegistration(node)).isFalse();
            assertThat(current.readInstanceSnapshot(node, null)).isNull();
        } finally {
            previous.unregister();
            current.unregister();
            redis.delete(MonitorInstanceRegistry.hostSourceIndexKey(node));
            factory.destroy();
        }
    }

    private MonitorInstanceRegistry registry(StringRedisTemplate redis, String node) {
        var properties = new MonitorProperties();
        properties.setHostId(node);
        properties.getCluster().setInternalBaseUrl("http://127.0.0.1:8080");
        var registry = new MonitorInstanceRegistry(redis, JsonMapper.builder().build(), properties, mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", node);
        return registry;
    }

    @Test
    @SuppressWarnings("unchecked")
    void onlineListBatchReadsCandidatesAndSkipsInstancesThatExpiredAfterIndexLookup() {
        var redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> index = mock(ZSetOperations.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForZSet()).thenReturn(index);
        when(redis.opsForValue()).thenReturn(values);
        when(index.range("sm:monitor:instances", 0, -1))
                .thenReturn(new LinkedHashSet<>(List.of("server-b", "expired", "server-a")));
        var keys = List.of("sm:monitor:instance:server-b", "sm:monitor:instance:expired", "sm:monitor:instance:server-a");
        var registry = new MonitorInstanceRegistry(redis, JsonMapper.builder().build(), new MonitorProperties(), mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", "server-a");
        var localStartup = ReflectionTestUtils.getField(registry, "startupId");
        when(values.multiGet(keys)).thenReturn(Arrays.asList(
                "{\"instanceId\":\"server-b\"}", null, "{\"instanceId\":\"server-a\",\"startupId\":\"" + localStartup + "\"}"));

        var online = registry.listOnline();
        assertThat(online).extracting(instance -> instance.getInstanceId()).containsExactly("server-a", "server-b");
        assertThat(online).extracting(instance -> instance.isCurrent()).containsExactly(true, false);
        verify(values).multiGet(keys);
        verify(values, never()).get(anyString());

        // 心跳内容来自时钟慢的节点，键尚在 Redis 中就不能被本机时钟再次判为过期。
        when(values.get("sm:monitor:instance:server-b")).thenReturn("{\"instanceId\":\"server-b\",\"lastSeenTime\":1}");
        assertThat(registry.require("server-b").getInstanceId()).isEqualTo("server-b");
    }

    @Test
    @SuppressWarnings("unchecked")
    void unregistersBeforeSmartLifecycleInfrastructureStops() {
        List<String> shutdownOrder = new ArrayList<>();
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zSet = mock(ZSetOperations.class);
        when(redisTemplate.execute(
                any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(),
                any(Object[].class)))
                .thenAnswer(
                        invocation -> {
                            shutdownOrder.add("unregister");
                            return 1L;
                        });
        when(redisTemplate.opsForZSet()).thenReturn(zSet);
        MonitorProperties properties = new MonitorProperties();
        properties.setHostId("test-host");
        properties.getCluster().setInternalBaseUrl("http://127.0.0.1:8080");
        MonitorInstanceRegistry registry = new MonitorInstanceRegistry(
                redisTemplate,
                JsonMapper.builder().build(),
                properties,
                mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", "instance1");

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(MonitorInstanceRegistry.class, () -> registry);
            context.registerBean(
                    SmartLifecycle.class,
                    () -> new SmartLifecycle() {
                        private boolean running;

                        @Override
                        public void start() {
                            running = true;
                        }

                        @Override
                        public void stop() {
                            shutdownOrder.add("infrastructure-stop");
                            running = false;
                        }

                        @Override
                        public boolean isRunning() {
                            return running;
                        }
                    });
            context.refresh();
        }

        org.junit.jupiter.api.Assertions.assertEquals(
                List.of("unregister", "infrastructure-stop"), shutdownOrder);
    }

    @Test
    void redisUnavailableAbortsApplicationReadyAndExposesRuntimeHeartbeatFailure() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.opsForValue()).thenThrow(new RedisConnectionFailureException("offline"));
        MonitorProperties properties = new MonitorProperties();
        properties.getCluster().setInternalBaseUrl("http://127.0.0.1:8080");
        MonitorInstanceRegistry registry = new MonitorInstanceRegistry(
                redisTemplate,
                JsonMapper.builder().build(),
                properties,
                mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", "instance1");
        ReflectionTestUtils.setField(registry, "applicationName", "smart-manage");
        ReflectionTestUtils.setField(registry, "applicationVersion", "test");
        properties.setHostId("test-host");

        assertThrows(BizException.class, registry::registerWhenReady);
        assertThrows(BizException.class, registry::heartbeat);
    }

    @Test
    @SuppressWarnings("unchecked")
    void duplicateActiveInstanceIdFailsFast() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(
                any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(),
                any(Object[].class)))
                .thenReturn(0L);
        MonitorProperties properties = new MonitorProperties();
        properties.setHostId("test-host");
        properties.getCluster().setInternalBaseUrl("http://127.0.0.1:8080");
        MonitorInstanceRegistry registry = new MonitorInstanceRegistry(
                redisTemplate,
                JsonMapper.builder().build(),
                properties,
                mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", "instance1");
        ReflectionTestUtils.setField(registry, "applicationName", "smart-manage");
        ReflectionTestUtils.setField(registry, "applicationVersion", "test");
        assertThrows(BizException.class, registry::registerWhenReady);

        registry.unregister();

        // 重复 ID 进程并不拥有注册租约，退出时不能误删真实进程的在线索引。
        verify(redisTemplate, never()).opsForZSet();
    }

    @Test
    @SuppressWarnings("unchecked")
    void onlyNewLeaseNeedsImmediateCatalogRefresh() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zSet = mock(ZSetOperations.class);
        when(redisTemplate.execute(
                any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(),
                any(Object[].class)))
                .thenReturn(2L, 1L, 2L);
        when(redisTemplate.opsForZSet()).thenReturn(zSet);
        MonitorCatalogAccessor catalog = mock(MonitorCatalogAccessor.class);
        MonitorProperties properties = new MonitorProperties();
        properties.setHostId("test-host");
        properties.getCluster().setInternalBaseUrl("http://127.0.0.1:8080");
        MonitorInstanceRegistry registry = new MonitorInstanceRegistry(
                redisTemplate, JsonMapper.builder().build(), properties, catalog);
        ReflectionTestUtils.setField(registry, "instanceId", "instance1");
        ReflectionTestUtils.setField(registry, "applicationName", "smart-manage");
        ReflectionTestUtils.setField(registry, "applicationVersion", "test");

        registry.registerWhenReady();
        // 租约仅保存在专用所有者键，供发布和注销脚本使用，不得复制进实例心跳。
        var arguments = ArgumentCaptor.forClass(Object[].class);
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), arguments.capture());
        String lease = (String) arguments.getValue()[0];
        assertThat(lease).isNotBlank();
        assertThat((String) arguments.getValue()[1]).contains("instance1").doesNotContain("registrationToken", lease);
        var registered = ArgumentCaptor.forClass(MonitorInstanceRegistry.RegisteredInstance.class);
        verify(catalog).touch(registered.capture(), any());
        var startupId = registered.getValue().getStartupId();
        assertThat(startupId).isNotNull();
        assertThrows(BizException.class, () -> registry.checkCurrentStartup(UUID.randomUUID()));
        clearInvocations(catalog);
        registry.heartbeat();
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.get("sm:monitor:instance-owner:instance1")).thenReturn(lease);
        registry.checkCurrentStartup(startupId);

        verify(catalog, never()).touch(any(), any());
        registry.heartbeat();
        verify(catalog).touch(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisDisconnectKeepsLocalEvaluationButNewOwnerSuspendsItUntilReregistration() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(2L)
                .thenThrow(new RedisConnectionFailureException("disconnect"))
                .thenReturn(0L, 2L, -1L);
        var properties = new MonitorProperties();
        properties.setHostId("test-host");
        properties.getCluster().setInternalBaseUrl("http://127.0.0.1:8080");
        var registry = new MonitorInstanceRegistry(redis, JsonMapper.builder().build(), properties, mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", "instance1");
        assertThat(registry.monitoringSuspended()).isTrue();
        registry.registerWhenReady();
        assertThrows(BizException.class, registry::heartbeat);
        assertThat(registry.monitoringSuspended()).isFalse();
        assertThrows(BizException.class, registry::heartbeat);
        assertThat(registry.monitoringSuspended()).isTrue();
        registry.heartbeat();
        assertThat(registry.monitoringSuspended()).isFalse();
        registry.publishSnapshots("test-host", "{}", "{}");
        assertThat(registry.monitoringSuspended()).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void expiredRegistrationHidesResidualSnapshot() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.multiGet(List.of("sm:monitor:instance:node", "sm:monitor:snapshot:instance:node")))
                .thenReturn(Arrays.asList(null, "stale"), List.of("registered", "fresh"));
        var registry = new MonitorInstanceRegistry(redis, JsonMapper.builder().build(), new MonitorProperties(), mock(MonitorCatalogAccessor.class));
        assertThat(registry.readInstanceSnapshot("node", null)).isNull();
        assertThat(registry.readInstanceSnapshot("node", null)).isEqualTo("fresh");
    }
}
