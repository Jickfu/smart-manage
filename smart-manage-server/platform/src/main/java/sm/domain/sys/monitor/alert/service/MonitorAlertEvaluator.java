package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.runtime.model.vo.HostSnapshotVO;
import sm.domain.sys.monitor.runtime.model.vo.InstanceSnapshotVO;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService.HostObservation;
import sm.domain.sys.monitor.runtime.service.MonitorTopologyService;
import sm.system.time.BusinessTime;

/** 仅评估预定义指标，同一对象的采样顺序由告警事务统一判定。 */
@Component
@RequiredArgsConstructor
@Slf4j
class MonitorAlertEvaluator {
    private static final String PARTITION_RULE = "PARTITION_UNHEALTHY";
    private final MonitorProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final MonitorSnapshotService snapshotService;
    private final MonitorInstanceRegistry instanceRegistry;
    private final MonitorTopologyService topologyService;
    private final MonitorAlertService alertService;
    private final MonitorMetricValueFormatter valueFormatter;

    @Scheduled(fixedDelayString = "${smart-manage.domain.sys.monitor.alert.evaluation-interval-ms}")
    void evaluate() {
        if (instanceRegistry.monitoringSuspended()) {
            return;
        }
        try {
            // 先固定本轮规则版本，采样期间启用的规则留到下一轮。
            List<Map<String, Object>> rules = enabledRules().stream()
                    .filter(rule -> !PARTITION_RULE.equals(rule.get("rule_code")))
                    .toList();
            if (rules.isEmpty()) {
                return;
            }
            Instant readStartedAt = ((Timestamp) rules.getFirst().get("read_started_at")).toInstant();
            HostObservation host = snapshotService.currentHostObservation(instanceRegistry.currentHostId());
            InstanceSnapshotVO instance = snapshotService.currentInstance();
            for (Map<String, Object> rule : rules) {
                if (!"INSTANCE_OFFLINE".equals(rule.get("rule_code"))) {
                    evaluateRule(rule, host, instance, readStartedAt);
                }
            }
            // 目录独立查询，失败时不影响本机指标评估。
            rules.stream().filter(rule -> "INSTANCE_OFFLINE".equals(rule.get("rule_code")))
                    .findFirst().ifPresent(this::evaluateOfflineInstances);
        } catch (Exception exception) {
            log.warn("监控告警评估失败", exception);
        }
    }

    private List<Map<String, Object>> enabledRules() {
        return jdbcTemplate.queryForList(
                "SELECT *,statement_timestamp() AS read_started_at FROM t_sys_monitor_alert_rule WHERE enabled=true ORDER BY id");
    }

    /** 分区属于共享数据库，独立低频采样；即使暂停归档或调度异常也能发现缺口。 */
    @Scheduled(fixedDelayString = "${smart-manage.domain.sys.monitor.alert.partition-evaluation-interval-ms}")
    void evaluatePartitions() {
        try {
            enabledRules().stream().filter(rule -> PARTITION_RULE.equals(rule.get("rule_code")))
                    .findFirst().ifPresent(this::evaluatePartitionRule);
        } catch (Exception exception) {
            log.warn("系统分区告警评估失败", exception);
        }
    }

    private void evaluatePartitionRule(Map<String, Object> rule) {
        Map<String, Object> sample;
        try {
            // 摘要列上限为 500 字符，保留异常总数，并优先显示默认分区及最早缺失的月份。
            sample = jdbcTemplate.queryForMap("""
                    SELECT statement_timestamp() AS observed_at, count(*) AS issue_count,
                           left(string_agg(concat_ws(' ', parent_name, to_char(month_start, 'YYYY-MM'), issue),
                                           '、' ORDER BY month_start NULLS FIRST, parent_name, issue), 450) AS details
                    FROM public.sm_partition_issues()
                    WHERE alert_after IS NULL OR alert_after <= timezone('Asia/Shanghai', statement_timestamp())
                    """);
        } catch (DataAccessException exception) {
            // 检查失败不能误报为已恢复，按本轮开始时间中断持续异常计时。
            log.warn("系统分区指标采集失败", exception);
            evaluateSample(rule, "PostgreSQL", ((Timestamp) rule.get("read_started_at")).toInstant(), null);
            return;
        }
        long count = ((Number) sample.get("issue_count")).longValue();
        String summary = count == 0 ? "系统分区正常" : "系统分区异常（共 " + count + " 项）：" + sample.get("details");
        evaluateSample(rule, "PostgreSQL", ((Timestamp) sample.get("observed_at")).toInstant(),
                count == 0 ? BigDecimal.ZERO : BigDecimal.ONE, summary);
    }

    private void evaluateOfflineInstances(Map<String, Object> rule) {
        long started = System.nanoTime();
        // 各节点都能接手评估。按数据库时间跳过本周期已处理的实例，不依赖某个节点持续连通数据库。
        // 查询后才上线的实例留到下轮。若多个节点同时读到待评估项，仍由逐对象事务和采样顺序收敛。
        var active = jdbcTemplate.queryForList("""
                SELECT instance_id,statement_timestamp() AS observed_at
                FROM t_sys_monitor_instance instance WHERE lifecycle='ACTIVE'
                AND NOT EXISTS (
                    SELECT 1 FROM t_sys_monitor_alert_observation observation
                    WHERE observation.rule_id=? AND observation.scope_id=instance.instance_id
                    AND observation.sampled_at>=date_bin(? * INTERVAL '1 millisecond',
                        statement_timestamp()::timestamp,TIMESTAMP '2000-01-01')
                )
                """, rule.get("id"), properties.getAlert().getEvaluationIntervalMs());
        if (active.isEmpty()) {
            return;
        }
        var online = topologyService.onlineInstances();
        Set<String> onlineIds = new HashSet<>();
        online.forEach(instance -> onlineIds.add(instance.getInstanceId()));
        for (var entry : active) {
            String instanceId = (String) entry.get("instance_id");
            Instant observedAt = ((Timestamp) entry.get("observed_at")).toInstant();
            evaluateSample(rule, instanceId, observedAt, onlineIds.contains(instanceId) ? BigDecimal.ZERO : BigDecimal.ONE);
        }
        log.debug("实例离线评估 candidates={} online={} elapsedMs={}", active.size(), onlineIds.size(),
                (System.nanoTime() - started) / 1_000_000);
    }

    private void evaluateRule(Map<String, Object> rule, HostObservation observation,
            InstanceSnapshotVO instance, Instant readStartedAt) {
        String code = (String) rule.get("rule_code");
        HostSnapshotVO host = observation == null ? null : observation.snapshot();
        boolean hostRule = "HOST".equals(rule.get("scope_type"));
        String scopeId = hostRule
                ? host == null ? instanceRegistry.currentHostId() : host.getHostId()
                : instance == null ? instanceRegistry.currentInstanceId() : instance.getInstanceId();
        if (hostRule ? host == null : instance == null) {
            // 未取得快照时按开始读取的时刻排序，慢请求不能在返回时打断更新的异常。
            evaluateSample(rule, scopeId, readStartedAt, null);
            return;
        }
        // 聚合快照中各项指标可能来自不同节点，分别使用它们的采样时间。
        Instant sampledAt = hostRule ? switch (code) {
            case "HOST_CPU_HIGH" -> observation.cpuTime();
            case "HOST_MEMORY_HIGH" -> observation.memoryTime();
            case "HOST_SWAP_HIGH" -> observation.swapTime();
            case "HOST_DISK_HIGH" -> observation.filesystemTime();
            default -> host.getSampleTime();
        } : instance.getSampleTime();
        Double metric = metric(code, host, instance);
        evaluateSample(rule, scopeId, sampledAt, metric == null ? null : BigDecimal.valueOf(metric));
    }

    private void evaluateSample(Map<String, Object> rule, String scopeId, Instant sampledAt, BigDecimal value) {
        evaluateSample(rule, scopeId, sampledAt, value, null);
    }

    private void evaluateSample(Map<String, Object> rule, String scopeId, Instant sampledAt, BigDecimal value, String sampleSummary) {
        Instant effectiveAt = ((Timestamp) rule.get("update_time")).toLocalDateTime().atZone(BusinessTime.ZONE).toInstant();
        if (sampledAt.isBefore(effectiveAt)) {
            return;
        }
        BigDecimal threshold = decimal(rule.get("threshold"));
        if (sampleSummary == null && value != null) {
            sampleSummary = summary(rule, scopeId, value, threshold);
        }
        alertService.evaluateInternal(new MonitorAlertEvaluation(
                ((Number) rule.get("id")).longValue(),
                (String) rule.get("rule_code"),
                (String) rule.get("scope_type"),
                scopeId,
                value,
                threshold,
                sampledAt,
                ((Number) rule.get("duration_seconds")).intValue(),
                decimal(rule.get("recovery_threshold")),
                ((Number) rule.get("repeat_interval_seconds")).intValue(),
                ((Number) rule.get("version")).intValue(),
                sampleSummary));
    }

    private Double metric(String code, HostSnapshotVO host, InstanceSnapshotVO instance) {
        return switch (code) {
            case "HOST_CPU_HIGH" -> host.getCpu().getUsage();
            case "HOST_MEMORY_HIGH" ->
                host.getMemory().isCollectorAvailable()
                        ? ratio(
                                host.getMemory().getTotal() - host.getMemory().getAvailable(),
                                host.getMemory().getTotal())
                        : null;
            case "HOST_SWAP_HIGH" ->
                host.getMemory().isCollectorAvailable()
                        ? ratio(host.getMemory().getSwapUsed(), host.getMemory().getSwapTotal())
                        : null;
            case "HOST_DISK_HIGH" ->
                !host.isFilesystemsAvailable()
                        ? null
                        : host.getFilesystems().stream()
                                .map(HostSnapshotVO.FilesystemInfo::getUsage)
                                .filter(Objects::nonNull)
                                .mapToDouble(Double::doubleValue)
                                .max()
                                .stream()
                                .boxed()
                                .findFirst()
                                .orElse(null);
            case "INSTANCE_HEAP_HIGH" ->
                instance.getMemory().isCollectorAvailable()
                        ? ratio(instance.getMemory().getHeapUsed(), instance.getMemory().getHeapMax())
                        : null;
            case "INSTANCE_BLOCKED_THREADS" ->
                instance.getThreads().isCollectorAvailable()
                        ? instance.getThreads().getStateCounts().getOrDefault("BLOCKED", 0).doubleValue()
                        : null;
            case "HTTP_ERROR_RATE_HIGH" -> instance.getHttp().getServerErrorRate();
            case "HTTP_LATENCY_HIGH" -> instance.getHttp().getP95Ms();
            case "DB_POOL_HIGH" ->
                instance.getDataSource().isCollectorAvailable()
                        ? ratio(instance.getDataSource().getActive(), instance.getDataSource().getMaxActive())
                        : null;
            case "DB_POOL_WAITING" ->
                instance.getDataSource().isCollectorAvailable()
                        ? (double) instance.getDataSource().getWaiting()
                        : null;
            case "REDIS_HEALTH_DOWN" -> healthDown(instance, "redis");
            default -> null;
        };
    }

    private Double healthDown(InstanceSnapshotVO snapshot, String name) {
        if (!snapshot.getHealth().isCollectorAvailable()) {
            return null;
        }
        return snapshot.getHealth().getComponents().stream()
                .filter(item -> name.equalsIgnoreCase(item.getName()))
                .findFirst()
                .map(InstanceSnapshotVO.HealthComponent::getStatus)
                .map(status -> switch (status) {
                    case "UP" -> 0d;
                    case "DOWN" -> 1d;
                    default -> null;
                })
                .orElse(null);
    }

    private Double ratio(long used, long total) {
        return total > 0 ? (double) used / total : null;
    }

    private BigDecimal decimal(Object value) {
        return value == null ? null : new BigDecimal(value.toString());
    }

    private String summary(
            Map<String, Object> rule, String scopeId, BigDecimal value, BigDecimal threshold) {
        if ("INSTANCE_OFFLINE".equals(rule.get("rule_code"))) {
            return (value.signum() == 0 ? "应用实例已恢复在线：" : "应用实例离线：") + scopeId;
        }
        String valueKind = (String) rule.get("value_kind");
        String displayUnit = (String) rule.get("display_unit");
        return rule.get("name")
                + "："
                + scopeId
                + " 当前值 "
                + valueFormatter.format(value, valueKind, displayUnit)
                + "，阈值 "
                + valueFormatter.format(threshold, valueKind, displayUnit);
    }
}
