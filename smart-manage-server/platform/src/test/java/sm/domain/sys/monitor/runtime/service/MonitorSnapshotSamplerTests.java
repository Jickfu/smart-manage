package sm.domain.sys.monitor.runtime.service;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.runtime.model.vo.HostObservationSourceVO;
import sm.domain.sys.monitor.runtime.model.vo.HostSnapshotVO;
import sm.domain.sys.monitor.runtime.model.vo.InstanceSnapshotVO;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MonitorSnapshotSamplerTests {
    @Test
    void publishesHostObservationUnderIndependentInstanceSourceKey() throws Exception {
        OshiHostMetricsProvider hostProvider = mock(OshiHostMetricsProvider.class);
        ApplicationMetricsProvider applicationProvider = mock(ApplicationMetricsProvider.class);
        MonitorInstanceRegistry registry = mock(MonitorInstanceRegistry.class);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        HostSnapshotVO host = host();
        when(hostProvider.collect(any())).thenReturn(host);
        when(applicationProvider.collect(any())).thenThrow(new IllegalStateException("unavailable"));
        when(registry.currentInstanceId()).thenReturn("api-01");
        MonitorProperties properties = new MonitorProperties();
        MonitorSnapshotSampler sampler = new MonitorSnapshotSampler(
                hostProvider,
                applicationProvider,
                new MonitorSnapshotStore(properties),
                jsonMapper,
                mock(JdbcTemplate.class),
                properties,
                registry);

        sampler.sampleCurrent();

        var jsonCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(registry).publishSnapshots(eq("host-a"), jsonCaptor.capture(), eq(""));
        HostObservationSourceVO published = jsonMapper.readValue(jsonCaptor.getValue(), HostObservationSourceVO.class);
        assertNotNull(published.getSnapshot());
        org.junit.jupiter.api.Assertions.assertEquals("host-a", published.getHostId());
        org.junit.jupiter.api.Assertions.assertEquals("api-01", published.getInstanceId());
    }

    @Test
    void suspendedProcessDoesNotCollectOrPersist() {
        var registry = mock(MonitorInstanceRegistry.class);
        when(registry.monitoringSuspended()).thenReturn(true);
        var host = mock(OshiHostMetricsProvider.class);
        var application = mock(ApplicationMetricsProvider.class);
        var store = mock(MonitorSnapshotStore.class);
        var jdbc = mock(JdbcTemplate.class);
        var sampler = new MonitorSnapshotSampler(host, application, store, JsonMapper.builder().build(), jdbc, new MonitorProperties(), registry);
        sampler.sampleCurrent();
        sampler.persistHistory();
        verifyNoInteractions(host, application, store, jdbc);
    }

    @Test
    void hostCollectorFailureDoesNotBlockInstanceSnapshot() {
        OshiHostMetricsProvider hostProvider = mock(OshiHostMetricsProvider.class);
        ApplicationMetricsProvider applicationProvider = mock(ApplicationMetricsProvider.class);
        when(hostProvider.collect(any())).thenThrow(new IllegalStateException("disk unsupported"));
        when(applicationProvider.collect(any())).thenReturn(instance());
        MonitorSnapshotStore store = new MonitorSnapshotStore(new MonitorProperties());
        sampler(hostProvider, applicationProvider, store).sampleCurrent();

        assertNull(store.currentHost());
        assertNotNull(store.currentInstance());
    }

    @Test
    void instanceCollectorFailureDoesNotBlockHostSnapshot() {
        OshiHostMetricsProvider hostProvider = mock(OshiHostMetricsProvider.class);
        ApplicationMetricsProvider applicationProvider = mock(ApplicationMetricsProvider.class);
        when(hostProvider.collect(any())).thenReturn(host());
        when(applicationProvider.collect(any())).thenThrow(new IllegalStateException("health failed"));
        MonitorSnapshotStore store = new MonitorSnapshotStore(new MonitorProperties());
        sampler(hostProvider, applicationProvider, store).sampleCurrent();

        assertNotNull(store.currentHost());
        assertNull(store.currentInstance());
    }

    @Test
    void staleSnapshotsAreUnavailableAndAreNotPersistedAgain() {
        MonitorProperties properties = new MonitorProperties();
        properties.getSampling().setSnapshotTtlSeconds(1);
        MonitorSnapshotStore store = new MonitorSnapshotStore(properties);
        HostSnapshotVO host = host();
        host.setSampleTime(Instant.now().minusSeconds(2));
        InstanceSnapshotVO instance = instance();
        instance.setSampleTime(Instant.now().minusSeconds(2));
        store.publishHost(host);
        store.publishInstance(instance);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MonitorSnapshotSampler sampler = new MonitorSnapshotSampler(
                mock(OshiHostMetricsProvider.class),
                mock(ApplicationMetricsProvider.class),
                store,
                JsonMapper.builder().build(),
                jdbcTemplate,
                properties,
                mock(MonitorInstanceRegistry.class));

        assertNull(store.currentHost());
        assertNull(store.currentInstance());
        sampler.persistHistory();
        verifyNoInteractions(jdbcTemplate);
    }

    private MonitorSnapshotSampler sampler(
            OshiHostMetricsProvider hostProvider,
            ApplicationMetricsProvider applicationProvider,
            MonitorSnapshotStore store) {
        return new MonitorSnapshotSampler(
                hostProvider,
                applicationProvider,
                store,
                JsonMapper.builder().build(),
                mock(JdbcTemplate.class),
                new MonitorProperties(),
                mock(MonitorInstanceRegistry.class));
    }

    private HostSnapshotVO host() {
        HostSnapshotVO value = new HostSnapshotVO();
        value.setHostId("host-a");
        value.setSampleTime(Instant.now());
        return value;
    }

    private InstanceSnapshotVO instance() {
        InstanceSnapshotVO value = new InstanceSnapshotVO();
        value.setInstanceId("instance-a");
        value.setSampleTime(Instant.now());
        return value;
    }
}
