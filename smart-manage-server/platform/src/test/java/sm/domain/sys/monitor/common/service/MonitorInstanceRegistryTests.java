package sm.domain.sys.monitor.common.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.redis.RedisConnectionFailureException;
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
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MonitorInstanceRegistryTests {

    @Test
    @SuppressWarnings("unchecked")
    void onlineListBatchReadsCandidatesAndSkipsInstancesThatExpiredAfterIndexLookup() {
        var redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> index = mock(ZSetOperations.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForZSet()).thenReturn(index);
        when(redis.opsForValue()).thenReturn(values);
        when(index.rangeByScore(eq("sm:monitor:instances"), anyDouble(), eq(Double.MAX_VALUE)))
                .thenReturn(new LinkedHashSet<>(List.of("server-b", "expired", "server-a")));
        var keys = List.of("sm:monitor:instance:server-b", "sm:monitor:instance:expired", "sm:monitor:instance:server-a");
        when(values.multiGet(keys)).thenReturn(Arrays.asList(
                "{\"instanceId\":\"server-b\"}", null, "{\"instanceId\":\"server-a\"}"));
        var registry = new MonitorInstanceRegistry(redis, JsonMapper.builder().build(), new MonitorProperties(), mock(MonitorCatalogAccessor.class));
        ReflectionTestUtils.setField(registry, "instanceId", "server-a");

        var online = registry.listOnline();
        assertThat(online).extracting(instance -> instance.getInstanceId()).containsExactly("server-a", "server-b");
        assertThat(online).extracting(instance -> instance.isCurrent()).containsExactly(true, false);
        verify(values).multiGet(keys);
        verify(values, never()).get(anyString());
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
        verify(catalog).touch(registered.capture());
        var startupId = registered.getValue().getStartupId();
        assertThat(startupId).isNotNull();
        assertThrows(BizException.class, () -> registry.checkCurrentStartup(UUID.randomUUID()));
        clearInvocations(catalog);
        registry.heartbeat();
        registry.checkCurrentStartup(startupId);

        verify(catalog, never()).touch(any());
        registry.heartbeat();
        verify(catalog).touch(any());
    }
}
