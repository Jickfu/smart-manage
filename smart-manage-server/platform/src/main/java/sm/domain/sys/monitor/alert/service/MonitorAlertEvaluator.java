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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.runtime.model.vo.HostSnapshotVO;
import sm.domain.sys.monitor.runtime.model.vo.InstanceSnapshotVO;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService.HostObservation;
import sm.domain.sys.monitor.runtime.service.MonitorTopologyService;
import sm.system.time.BusinessTime;

/** 仅评估预定义规则类型；多实例并发由活动事件唯一约束和事务行锁收敛。 */
@Component
@RequiredArgsConstructor
@Slf4j
class MonitorAlertEvaluator {
    private final JdbcTemplate jdbcTemplate;
    private final MonitorSnapshotService snapshotService;
    private final MonitorInstanceRegistry instanceRegistry;
    private final MonitorTopologyService topologyService;
    private final MonitorAlertService alertService;
    private final MonitorMetricValueFormatter valueFormatter;

    @Scheduled(fixedDelayString = "${smart-manage.domain.sys.monitor.alert.evaluation-interval-ms}")
    void evaluate() {
        try {
            // 先固定本轮规则版本，采样期间启用的规则留到下一轮。
            List<Map<String, Object>> rules = enabledRules();
            HostObservation hostSnapshot = snapshotService.currentHostObservation(instanceRegistry.currentHostId());
            InstanceSnapshotVO instanceSnapshot = snapshotService.currentInstance();
            for (Map<String, Object> rule : rules) {
                evaluateRule(rule, hostSnapshot, instanceSnapshot);
            }
            rules.stream()
                    .filter(rule -> "INSTANCE_OFFLINE".equals(rule.get("rule_code")))
                    .findFirst()
                    .ifPresent(this::evaluateOfflineInstances);
        } catch (Exception exception) {
            log.warn("监控告警评估失败", exception);
        }
    }

    private void evaluateOfflineInstances(Map<String, Object> rule) {
        Set<String> onlineIds = new HashSet<>();
        topologyService.onlineInstances().forEach(instance -> onlineIds.add(instance.getInstanceId()));
        for (Map<String, Object> instance : jdbcTemplate.queryForList(
                "SELECT instance_id FROM t_sys_monitor_instance WHERE lifecycle='ACTIVE'")) {
            String instanceId = (String) instance.get("instance_id");
            BigDecimal value = onlineIds.contains(instanceId) ? BigDecimal.ZERO : BigDecimal.ONE;
            BigDecimal threshold = decimal(rule.get("threshold"));
            MonitorAlertEvaluation evaluation = new MonitorAlertEvaluation(
                    ((Number) rule.get("id")).longValue(),
                    "INSTANCE_OFFLINE",
                    "INSTANCE",
                    instanceId,
                    value,
                    threshold,
                    value.compareTo(threshold) >= 0,
                    ((Number) rule.get("duration_seconds")).intValue(),
                    decimal(rule.get("recovery_threshold")),
                    ((Number) rule.get("repeat_interval_seconds")).intValue(),
                    ((Number) rule.get("version")).intValue(),
                    onlineIds.contains(instanceId) ? "应用实例已恢复在线：" + instanceId : "应用实例离线：" + instanceId);
            try {
                alertService.evaluateInternal(evaluation);
            } catch (DuplicateKeyException ignored) {
            }
        }
    }

    private List<Map<String, Object>> enabledRules() {
        return jdbcTemplate.queryForList(
                "SELECT * FROM t_sys_monitor_alert_rule WHERE enabled=true ORDER BY id");
    }

    private void evaluateRule(
            Map<String, Object> rule, HostObservation observation, InstanceSnapshotVO instance) {
        String code = (String) rule.get("rule_code");
        String scopeType = (String) rule.get("scope_type");
        if ("INSTANCE_OFFLINE".equals(code)) {
            return;
        } // 由在线注册 TTL 和持久化目录的独立检查处理。
        long ruleId = ((Number) rule.get("id")).longValue();
        int version = ((Number) rule.get("version")).intValue();
        HostSnapshotVO host = observation == null ? null : observation.snapshot();
        boolean hostRule = "HOST".equals(scopeType);
        String scopeId = hostRule
                ? host == null ? instanceRegistry.currentHostId() : host.getHostId()
                : instance == null ? instanceRegistry.currentInstanceId() : instance.getInstanceId();
        if (hostRule ? host == null : instance == null) {
            alertService.metricUnavailable(ruleId, version, scopeType, scopeId);
            return;
        }
        // 共享主机快照可能混合多次采样，不能用整个快照的最新时间替代本条指标的采样时间。
        Instant sampledAt = hostRule ? switch (code) {
            case "HOST_CPU_HIGH" -> observation.cpuTime();
            case "HOST_MEMORY_HIGH" -> observation.memoryTime();
            case "HOST_SWAP_HIGH" -> observation.swapTime();
            case "HOST_DISK_HIGH" -> observation.filesystemTime();
            default -> host.getSampleTime();
        } : instance.getSampleTime();
        Instant effectiveAt = ((Timestamp) rule.get("update_time")).toLocalDateTime().atZone(BusinessTime.ZONE).toInstant();
        if (sampledAt.isBefore(effectiveAt)) {
            return;
        }
        Double metric = metric(code, host, instance);
        if (metric == null) {
            alertService.metricUnavailable(ruleId, version, scopeType, scopeId);
            return;
        }
        BigDecimal value = BigDecimal.valueOf(metric);
        BigDecimal threshold = decimal(rule.get("threshold"));
        BigDecimal recovery = decimal(rule.get("recovery_threshold"));
        boolean violation = value.compareTo(threshold) >= 0;
        MonitorAlertEvaluation evaluation = new MonitorAlertEvaluation(
                ruleId,
                code,
                scopeType,
                scopeId,
                value,
                threshold,
                violation,
                ((Number) rule.get("duration_seconds")).intValue(),
                recovery,
                ((Number) rule.get("repeat_interval_seconds")).intValue(),
                version,
                summary(rule, scopeId, value, threshold));
        try {
            alertService.evaluateInternal(evaluation);
        } catch (DuplicateKeyException ignored) {
            /* 另一实例已创建同一活动事件，下次采样继续评估。 */
        }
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
