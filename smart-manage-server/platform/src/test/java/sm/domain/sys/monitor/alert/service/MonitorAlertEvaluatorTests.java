package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import com.alibaba.druid.DbType;
import com.alibaba.druid.sql.visitor.ParameterizedOutputVisitorUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.domain.sys.monitor.common.model.vo.MonitorInstanceVO;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.runtime.model.vo.HostObservationSourceVO;
import sm.domain.sys.monitor.runtime.model.vo.HostSnapshotVO;
import sm.domain.sys.monitor.runtime.model.vo.InstanceSnapshotVO;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService.HostObservation;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotServiceTestFactory;
import sm.domain.sys.monitor.runtime.service.MonitorTopologyService;
import sm.system.time.BusinessTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MonitorAlertEvaluatorTests {
    private static final String ENABLED_RULES = "SELECT *,statement_timestamp() AS read_started_at FROM t_sys_monitor_alert_rule WHERE enabled=true ORDER BY id";

    @Test
    void healthyNodeChecksOfflineInstancesEvenWhenFirstRegisteredNodeIsStillOnline() {
        var jdbc = mock(JdbcTemplate.class);
        var alerts = mock(MonitorAlertService.class);
        var topology = mock(MonitorTopologyService.class);
        var registry = mock(MonitorInstanceRegistry.class);
        when(jdbc.queryForList(ENABLED_RULES)).thenReturn(List.of(rule(7L, "INSTANCE_OFFLINE", "INSTANCE")));
        Timestamp observed = Timestamp.from(Instant.now());
        when(jdbc.queryForList(contains("WHERE lifecycle='ACTIVE'"), org.mockito.ArgumentMatchers.eq(7L), org.mockito.ArgumentMatchers.eq(10000L))).thenReturn(List.of(
                Map.of("instance_id", "offline", "observed_at", observed),
                Map.of("instance_id", "second", "observed_at", observed)));
        var joining = new MonitorInstanceVO();
        joining.setInstanceId("before-catalog");
        var first = new MonitorInstanceVO();
        first.setInstanceId("first");
        var current = new MonitorInstanceVO();
        current.setInstanceId("second");
        current.setCurrent(true);
        when(topology.onlineInstances()).thenReturn(List.of(joining, first, current));
        var evaluator = new MonitorAlertEvaluator(new MonitorProperties(), jdbc, mock(MonitorSnapshotService.class), registry, topology, alerts, new MonitorMetricValueFormatter());
        evaluator.evaluate();
        var captured = ArgumentCaptor.forClass(MonitorAlertEvaluation.class);
        verify(alerts, times(2)).evaluateInternal(captured.capture());
        assertEquals(List.of(BigDecimal.ONE, BigDecimal.ZERO), captured.getAllValues().stream().map(MonitorAlertEvaluation::value).toList());
        when(registry.monitoringSuspended()).thenReturn(true);
        evaluator.evaluate();
        verifyNoMoreInteractions(alerts);
    }

    @Test
    void partitionChecksSkipHighFrequencySnapshotsAndNeverReportFailedSamplingAsHealthy() {
        var jdbc = mock(JdbcTemplate.class);
        var snapshotService = mock(MonitorSnapshotService.class);
        var alertService = mock(MonitorAlertService.class);
        var evaluator = new MonitorAlertEvaluator(new MonitorProperties(), jdbc, snapshotService, mock(MonitorInstanceRegistry.class),
                mock(MonitorTopologyService.class), alertService, new MonitorMetricValueFormatter());
        var rule = rule(14L, "PARTITION_UNHEALTHY", "DATABASE");
        when(jdbc.queryForList(ENABLED_RULES)).thenReturn(List.of(rule));
        when(jdbc.queryForMap(contains("sm_partition_issues()")))
                .thenThrow(new DataAccessResourceFailureException("分区检查暂不可用"));

        evaluator.evaluate();
        verifyNoInteractions(snapshotService, alertService);
        evaluator.evaluatePartitions();

        var captured = ArgumentCaptor.forClass(MonitorAlertEvaluation.class);
        verify(alertService).evaluateInternal(captured.capture());
        var sample = captured.getValue();
        assertEquals("DATABASE", sample.scopeType());
        assertEquals("PostgreSQL", sample.scopeId());
        assertEquals(((Timestamp) rule.get("read_started_at")).toInstant(), sample.sampledAt());
        assertNull(sample.value());
        assertNull(sample.summary());
        // PostgreSQL 能运行的语法也必须能被数据源的慢 SQL 统计解析，避免每次采样写错误日志。
        var statement = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForMap(statement.capture());
        ParameterizedOutputVisitorUtils.parameterize(statement.getValue(), DbType.postgresql);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void evaluatesValidCpuSourceOnlyWhenSampledUnderCurrentRule(boolean editedSinceSample) throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> sortedSet = mock(ZSetOperations.class);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        MonitorProperties properties = new MonitorProperties();
        MonitorInstanceRegistry registry = mock(MonitorInstanceRegistry.class);
        when(registry.currentHostId()).thenReturn("host-a");
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(redisTemplate.opsForZSet()).thenReturn(sortedSet);
        when(sortedSet.range("sm:monitor:snapshot:host-sources:host-a", 0, -1))
                .thenReturn(new LinkedHashSet<>(List.of("api-01", "api-02")));
        Instant now = Instant.now();
        HostObservationSourceVO valid = source("api-01", now.minusSeconds(5), .95);
        HostObservationSourceVO restarting = source("api-02", now, null);
        when(values.multiGet(
                List.of(
                        "sm:monitor:snapshot:host-source:host-a:api-01",
                        "sm:monitor:instance:api-01",
                        "sm:monitor:snapshot:host-source:host-a:api-02",
                        "sm:monitor:instance:api-02")))
                .thenReturn(
                        List.of(
                                jsonMapper.writeValueAsString(valid), "{\"instanceId\":\"api-01\",\"hostId\":\"host-a\"}",
                                jsonMapper.writeValueAsString(restarting), "{\"instanceId\":\"api-02\",\"hostId\":\"host-a\"}"));
        MonitorSnapshotService snapshotService = MonitorSnapshotServiceTestFactory.create(
                registry, redisTemplate, jsonMapper, jdbcTemplate, properties);
        when(jdbcTemplate.queryForList(ENABLED_RULES))
                .thenReturn(List.of(rule(1L, "HOST_CPU_HIGH", "HOST", editedSinceSample ? now.minusSeconds(2) : now.minusSeconds(10))));
        MonitorAlertService alertService = mock(MonitorAlertService.class);
        MonitorAlertEvaluator evaluator = new MonitorAlertEvaluator(new MonitorProperties(),
                jdbcTemplate,
                snapshotService,
                registry,
                mock(MonitorTopologyService.class),
                alertService,
                new MonitorMetricValueFormatter());

        evaluator.evaluate();
        if (editedSinceSample) {
            // 新实例有新鲜心跳但 CPU 未就绪，旧实例的有效值早于规则变更，不能用于触发或打断计时。
            verifyNoInteractions(alertService);
            return;
        }

        ArgumentCaptor<MonitorAlertEvaluation> evaluation = ArgumentCaptor.forClass(MonitorAlertEvaluation.class);
        verify(alertService).evaluateInternal(evaluation.capture());
        assertEquals(0, BigDecimal.valueOf(.95).compareTo(evaluation.getValue().value()));
        assertEquals(now.minusSeconds(5), evaluation.getValue().sampledAt());
        verifyNoMoreInteractions(alertService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DOWN", "UP", "UNKNOWN", "OUT_OF_SERVICE", "MISSING"})
    void onlyExplicitRedisHealthStatesEnterAlertEvaluation(String status) {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MonitorSnapshotService snapshotService = mock(MonitorSnapshotService.class);
        MonitorAlertService alertService = mock(MonitorAlertService.class);
        MonitorInstanceRegistry registry = mock(MonitorInstanceRegistry.class);
        InstanceSnapshotVO instance = new InstanceSnapshotVO();
        instance.setInstanceId("instance-a");
        instance.setSampleTime(Instant.parse("2026-01-01T00:00:00Z"));
        InstanceSnapshotVO.HealthComponent redis = new InstanceSnapshotVO.HealthComponent();
        redis.setName("redis");
        redis.setStatus(status);
        InstanceSnapshotVO.HealthInfo health = new InstanceSnapshotVO.HealthInfo();
        health.setCollectorAvailable(true);
        health.setComponents("MISSING".equals(status) ? List.of() : List.of(redis));
        instance.setHealth(health);
        when(snapshotService.currentInstance()).thenReturn(instance);
        when(registry.currentHostId()).thenReturn("host-a");
        when(jdbcTemplate.queryForList(ENABLED_RULES))
                .thenReturn(
                        List.of(
                                Map.ofEntries(
                                        Map.entry("id", 1L),
                                        Map.entry("read_started_at", Timestamp.from(Instant.now())),
                                        Map.entry("update_time", Timestamp.valueOf("2025-01-01 00:00:00")),
                                        Map.entry("rule_code", "REDIS_HEALTH_DOWN"),
                                        Map.entry("name", "Redis 健康异常"),
                                        Map.entry("scope_type", "INSTANCE"),
                                        Map.entry("threshold", BigDecimal.ONE),
                                        Map.entry("recovery_threshold", BigDecimal.ZERO),
                                        Map.entry("duration_seconds", 0),
                                        Map.entry("repeat_interval_seconds", 1800),
                                        Map.entry("version", 3),
                                        Map.entry("value_kind", "BOOLEAN"),
                                        Map.entry("display_unit", ""))));
        MonitorAlertEvaluator evaluator = new MonitorAlertEvaluator(new MonitorProperties(),
                jdbcTemplate,
                snapshotService,
                registry,
                mock(MonitorTopologyService.class),
                alertService,
                new MonitorMetricValueFormatter());

        evaluator.evaluate();

        ArgumentCaptor<MonitorAlertEvaluation> evaluation = ArgumentCaptor.forClass(MonitorAlertEvaluation.class);
        verify(alertService).evaluateInternal(evaluation.capture());
        assertEquals("REDIS_HEALTH_DOWN", evaluation.getValue().ruleCode());
        assertEquals(3, evaluation.getValue().ruleVersion());
        assertEquals(instance.getSampleTime(), evaluation.getValue().sampledAt());
        if (!"DOWN".equals(status) && !"UP".equals(status)) {
            assertNull(evaluation.getValue().value());
            return;
        }
        BigDecimal expected = "DOWN".equals(status) ? BigDecimal.ONE : BigDecimal.ZERO;
        assertEquals(0, expected.compareTo(evaluation.getValue().value()));
        if ("DOWN".equals(status)) {
            assertEquals("Redis 健康异常：instance-a 当前值 异常，阈值 异常", evaluation.getValue().summary());
        }
    }

    @Test
    void hostRulesUseCanonicalSnapshotAndKeepCollectorAvailabilityIndependent() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MonitorSnapshotService snapshotService = mock(MonitorSnapshotService.class);
        MonitorAlertService alertService = mock(MonitorAlertService.class);
        MonitorInstanceRegistry registry = mock(MonitorInstanceRegistry.class);
        HostSnapshotVO canonicalHost = new HostSnapshotVO();
        canonicalHost.setHostId("host-a");
        HostSnapshotVO.CpuInfo cpu = new HostSnapshotVO.CpuInfo();
        cpu.setUsage(.95);
        canonicalHost.setCpu(cpu);
        canonicalHost.setMemory(new HostSnapshotVO.MemoryInfo());
        InstanceSnapshotVO instance = new InstanceSnapshotVO();
        instance.setInstanceId("instance-a");
        instance.setSampleTime(Instant.now());
        instance.setDataSource(new InstanceSnapshotVO.DataSourceInfo());
        when(registry.currentHostId()).thenReturn("host-a");
        Instant now = Instant.now();
        when(snapshotService.currentHostObservation("host-a")).thenReturn(new HostObservation(canonicalHost, now, now, now, now));
        when(snapshotService.currentInstance()).thenReturn(instance);
        when(jdbcTemplate.queryForList(ENABLED_RULES))
                .thenReturn(
                        List.of(
                                rule(1L, "HOST_CPU_HIGH", "HOST"),
                                rule(2L, "HOST_MEMORY_HIGH", "HOST"),
                                rule(3L, "DB_POOL_HIGH", "INSTANCE")));
        MonitorAlertEvaluator evaluator = new MonitorAlertEvaluator(new MonitorProperties(),
                jdbcTemplate,
                snapshotService,
                registry,
                mock(MonitorTopologyService.class),
                alertService,
                new MonitorMetricValueFormatter());

        evaluator.evaluate();

        ArgumentCaptor<MonitorAlertEvaluation> evaluation = ArgumentCaptor.forClass(MonitorAlertEvaluation.class);
        verify(alertService, times(3)).evaluateInternal(evaluation.capture());
        var samples = evaluation.getAllValues();
        assertEquals("HOST_CPU_HIGH", samples.getFirst().ruleCode());
        assertEquals(0, BigDecimal.valueOf(.95).compareTo(samples.getFirst().value()));
        assertEquals("host-a", samples.get(1).scopeId());
        assertNull(samples.get(1).value());
        assertEquals("instance-a", samples.get(2).scopeId());
        assertNull(samples.get(2).value());
    }

    @Test
    void ignoresPreChangeInstanceSampleAndRulesEnabledDuringSampling() {
        var jdbc = mock(JdbcTemplate.class);
        var snapshots = mock(MonitorSnapshotService.class);
        var alerts = mock(MonitorAlertService.class);
        var registry = mock(MonitorInstanceRegistry.class);
        Instant changedAt = Instant.parse("2026-01-01T16:00:00Z");
        InstanceSnapshotVO instance = new InstanceSnapshotVO();
        instance.setInstanceId("instance-a");
        instance.setSampleTime(changedAt.minusSeconds(1));
        instance.setDataSource(new InstanceSnapshotVO.DataSourceInfo());
        when(jdbc.queryForList(ENABLED_RULES)).thenReturn(List.of(rule(1L, "DB_POOL_HIGH", "INSTANCE", changedAt)));
        when(snapshots.currentInstance()).thenAnswer(call -> {
            // 读取实例的过程中启用另一规则，本轮不应对它执行任何评估。
            when(jdbc.queryForList(ENABLED_RULES)).thenReturn(List.of(rule(2L, "DB_POOL_WAITING", "INSTANCE")));
            return instance;
        });
        new MonitorAlertEvaluator(new MonitorProperties(), jdbc, snapshots, registry, mock(MonitorTopologyService.class), alerts, new MonitorMetricValueFormatter()).evaluate();
        verify(snapshots).currentInstance();
        verifyNoInteractions(alerts);
    }

    @Test
    void unavailableCanonicalHostUsesMetricUnavailableEvenWhenLocalHostCouldExist() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MonitorSnapshotService snapshotService = mock(MonitorSnapshotService.class);
        MonitorAlertService alertService = mock(MonitorAlertService.class);
        MonitorInstanceRegistry registry = mock(MonitorInstanceRegistry.class);
        when(registry.currentHostId()).thenReturn("host-a");
        when(jdbcTemplate.queryForList(ENABLED_RULES))
                .thenReturn(List.of(rule(1L, "HOST_CPU_HIGH", "HOST")));
        MonitorAlertEvaluator evaluator = new MonitorAlertEvaluator(new MonitorProperties(),
                jdbcTemplate,
                snapshotService,
                registry,
                mock(MonitorTopologyService.class),
                alertService,
                new MonitorMetricValueFormatter());

        evaluator.evaluate();

        var sample = ArgumentCaptor.forClass(MonitorAlertEvaluation.class);
        verify(alertService).evaluateInternal(sample.capture());
        assertEquals("host-a", sample.getValue().scopeId());
        assertNull(sample.getValue().value());
    }

    private Map<String, Object> rule(long id, String code, String scope) {
        return rule(id, code, scope, Instant.EPOCH);
    }

    private Map<String, Object> rule(long id, String code, String scope, Instant updatedAt) {
        return Map.ofEntries(
                Map.entry("id", id),
                Map.entry("read_started_at", Timestamp.from(Instant.now())),
                Map.entry("update_time", Timestamp.valueOf(LocalDateTime.ofInstant(updatedAt, BusinessTime.ZONE))),
                Map.entry("rule_code", code),
                Map.entry("name", code),
                Map.entry("scope_type", scope),
                Map.entry("threshold", BigDecimal.ONE),
                Map.entry("recovery_threshold", BigDecimal.ZERO),
                Map.entry("duration_seconds", 0),
                Map.entry("repeat_interval_seconds", 1800),
                Map.entry("version", 3),
                Map.entry("value_kind", "RATIO"),
                Map.entry("display_unit", "%"));
    }

    private HostObservationSourceVO source(String instanceId, Instant sampleTime, Double cpuUsage) {
        HostSnapshotVO snapshot = new HostSnapshotVO();
        snapshot.setHostId("host-a");
        snapshot.setSampleTime(sampleTime);
        HostSnapshotVO.CpuInfo cpu = new HostSnapshotVO.CpuInfo();
        cpu.setUsage(cpuUsage);
        snapshot.setCpu(cpu);
        snapshot.setMemory(new HostSnapshotVO.MemoryInfo());
        snapshot.setFilesystems(List.of());
        snapshot.setIo(new HostSnapshotVO.IoInfo());
        HostObservationSourceVO source = new HostObservationSourceVO();
        source.setHostId("host-a");
        source.setInstanceId(instanceId);
        source.setObservedAt(snapshot.getSampleTime());
        source.setSnapshot(snapshot);
        return source;
    }
}
