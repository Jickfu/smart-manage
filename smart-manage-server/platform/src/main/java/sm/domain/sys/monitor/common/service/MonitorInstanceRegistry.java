package sm.domain.sys.monitor.common.service;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import oshi.SystemInfo;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.monitor.common.config.MonitorProperties;
import sm.domain.sys.monitor.common.model.vo.MonitorInstanceVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/** Redis 在线实例注册表；实例详情独立 TTL，索引只用于发现候选实例。 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MonitorInstanceRegistry {
    public static final String INDEX_KEY = "sm:monitor:instances";
    public static final String INSTANCE_KEY_PREFIX = "sm:monitor:instance:";
    private static final String OWNER_KEY_PREFIX = "sm:monitor:instance-owner:";
    private static final String SNAPSHOT_KEY_PREFIX = "sm:monitor:snapshot:instance:";
    // 索引分数存 Redis 时钟下各自的过期毫秒，不能用一台 JVM 的时间或 TTL 清理其他节点。
    private static final DefaultRedisScript<Long> CLAIM_SCRIPT = new DefaultRedisScript<>(
            """
          local owner = redis.call('GET', KEYS[2])
          if (not owner) or owner == ARGV[1] then
            local clock = redis.call('TIME')
            local now = clock[1] * 1000 + math.floor(clock[2] / 1000)
            if not owner then redis.call('DEL', KEYS[4], KEYS[5]) end
            redis.call('PSETEX', KEYS[1], ARGV[3], ARGV[2])
            redis.call('PSETEX', KEYS[2], ARGV[3], ARGV[1])
            redis.call('ZADD', KEYS[3], now + tonumber(ARGV[3]), ARGV[4])
            redis.call('ZREMRANGEBYSCORE', KEYS[3], '-inf', now)
            return owner and 1 or 2
          end
          return 0
          """,
            Long.class);
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            """
if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
redis.call('DEL', KEYS[1], KEYS[2], KEYS[4], KEYS[5])
redis.call('ZREM', KEYS[3], ARGV[2])
return 1
""",
            Long.class);
    // 进程可能在采集期间被同名节点接管；身份校验与快照写入必须在同一次 Redis 操作中完成。
    private static final DefaultRedisScript<Long> PUBLISH_SCRIPT = new DefaultRedisScript<>("""
            local owner = redis.call('GET', KEYS[1])
            if not owner then return 0 end
            if owner ~= ARGV[1] then return -1 end
            if ARGV[2] ~= '' then redis.call('PSETEX', KEYS[2], ARGV[4], ARGV[2]) end
            if ARGV[3] ~= '' then
              local clock = redis.call('TIME')
              local now = clock[1] * 1000 + math.floor(clock[2] / 1000)
              redis.call('PSETEX', KEYS[3], ARGV[4], ARGV[3])
              redis.call('ZADD', KEYS[4], now + tonumber(ARGV[4]), ARGV[5])
              redis.call('ZREMRANGEBYSCORE', KEYS[4], '-inf', now)
              redis.call('PEXPIRE', KEYS[4], ARGV[4])
            end
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final MonitorProperties properties;
    private final MonitorCatalogAccessor catalogAccessor;
    private final SystemInfo systemInfo = new SystemInfo();
    // 每次应用启动独立生成，供目录与命令绑定同一进程。Redis 注册所有权令牌不对外暴露。
    private final UUID startupId = UUID.randomUUID();
    private final String registrationToken = UUID.randomUUID().toString();
    private volatile long lastCatalogRefreshTime;
    // 临时失联时继续本地采样和 Redis 告警。尚未登记、已确认被接管或退出时停止当前进程写入。
    private volatile boolean monitoringSuspended = true;
    private boolean closing;

    @Value("${smart-manage.system.runtime.instance-id}")
    private String instanceId;

    @Value("${spring.application.name}")
    private String applicationName;

    @Value("${spring.application.version:unknown}")
    private String applicationVersion;

    @EventListener(ApplicationReadyEvent.class)
    public void registerWhenReady() {
        // Redis 是系统基础设施，启动阶段注册失败必须中止启动，禁止伪装成可用实例。
        heartbeat();
    }

    @Scheduled(fixedDelayString = "${smart-manage.domain.sys.monitor.cluster.heartbeat-interval-ms:10000}")
    public synchronized void heartbeat() {
        if (closing) {
            return;
        }
        MonitorProperties.Cluster cluster = properties.getCluster();
        validateInternalBaseUrl(cluster.getInternalBaseUrl());
        long now = System.currentTimeMillis();
        RegisteredInstance registeredInstance = new RegisteredInstance();
        registeredInstance.setStartupId(startupId);
        registeredInstance.setInstanceId(instanceId);
        registeredInstance.setHostId(resolveHostId());
        registeredInstance.setHostName(
                systemInfo.getOperatingSystem().getNetworkParams().getHostName());
        registeredInstance.setOsName(systemInfo.getOperatingSystem().getFamily());
        registeredInstance.setOsVersion(systemInfo.getOperatingSystem().getVersionInfo().getVersion());
        registeredInstance.setArch(System.getProperty("os.arch"));
        registeredInstance.setApplicationName(applicationName);
        registeredInstance.setApplicationVersion(applicationVersion);
        registeredInstance.setInternalBaseUrl(normalizeBaseUrl(cluster.getInternalBaseUrl()));
        registeredInstance.setStartTime(ManagementFactory.getRuntimeMXBean().getStartTime());
        registeredInstance.setLastSeenTime(now);
        try {
            Long claimed = redisTemplate.execute(
                    CLAIM_SCRIPT,
                    registrationKeys(registeredInstance.getHostId()),
                    registrationToken,
                    jsonMapper.writeValueAsString(registeredInstance),
                    Long.toString(cluster.getInstanceTtlMs()), instanceId);
            if (Long.valueOf(0).equals(claimed)) {
                monitoringSuspended = true;
                throw new BizException(ResultEnum.CONFIG_ERROR, "instanceId 已被另一个活跃进程注册：" + instanceId);
            }
            if (claimed == null) {
                throw new BizException(ResultEnum.CONFIG_ERROR, "在线实例注册未返回租约状态");
            }
            // 2 表示首次取得或断连后重新取得租约，立即恢复目录；若写入失败，下次续租继续同步。
            if (claimed == 2) {
                lastCatalogRefreshTime = 0;
            }
            if (now - lastCatalogRefreshTime >= cluster.getCatalogRefreshIntervalMs()) {
                catalogAccessor.touch(registeredInstance, this::verifyLease);
                lastCatalogRefreshTime = now;
            }
            monitoringSuspended = false;
        } catch (BizException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "在线实例注册失败", exception);
        }
    }

    public List<MonitorInstanceVO> listOnline() {
        // 索引仅给出候选 ID，是否存活以同一 Redis 中心跳键的 TTL 为准。
        var instanceIds = redisTemplate.opsForZSet().range(INDEX_KEY, 0, -1);
        if (instanceIds == null || instanceIds.isEmpty()) {
            heartbeat();
            instanceIds = redisTemplate.opsForZSet().range(INDEX_KEY, 0, -1);
        }
        if (instanceIds == null || instanceIds.isEmpty()) {
            return List.of();
        }
        List<String> keys = instanceIds.stream().map(this::instanceKey).toList();
        List<MonitorInstanceVO> result = new ArrayList<>();
        try {
            // 索引查询与批读之间心跳可能到期，MGET 对应位置返回 null。
            for (String json : redisTemplate.opsForValue().multiGet(keys)) {
                RegisteredInstance registered = decode(json);
                if (registered != null) {
                    result.add(toVO(registered));
                }
            }
        } catch (Exception exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "读取在线实例注册信息失败", exception);
        }
        result.sort(Comparator.comparing(MonitorInstanceVO::getInstanceId));
        return result;
    }

    public RegisteredInstance require(String targetInstanceId) {
        String resolvedInstanceId = targetInstanceId == null || targetInstanceId.isBlank()
                ? instanceId
                : targetInstanceId.trim();
        RegisteredInstance registeredInstance = read(resolvedInstanceId);
        if (registeredInstance == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "目标实例不在线或已过期");
        }
        return registeredInstance;
    }

    /** 诊断命令只允许路由到用户选择时的那次启动，不能把旧确认交给接管者。 */
    public RegisteredInstance require(String targetInstanceId, UUID expectedStartupId) {
        RegisteredInstance registered = require(targetInstanceId);
        if (expectedStartupId == null || !expectedStartupId.equals(registered.getStartupId())) {
            throw startupConflict();
        }
        return registered;
    }

    public boolean isCurrent(RegisteredInstance registered) {
        return Objects.equals(instanceId, registered.getInstanceId()) && startupId.equals(registered.getStartupId());
    }

    /** 必须在实际访问进程内存前核对，路由之后目标节点仍可能重启。 */
    public void checkCurrentStartup(UUID expectedStartupId) {
        if (!startupId.equals(expectedStartupId)) {
            throw startupConflict();
        }
        // 发送方读到目录后仍可能发生接管。旧 JVM 即使还能接收请求，也不能再操作进程内数据。
        verifyLease();
    }

    static BizException startupConflict() {
        return new BizException(ResultEnum.DATA_CONFLICT, "目标实例已重启，请刷新后重试");
    }

    public String currentInstanceId() {
        return instanceId;
    }

    public String currentHostId() {
        return resolveHostId();
    }

    public boolean monitoringSuspended() {
        return monitoringSuspended;
    }

    public static LocalDateTime processStartedAt() {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()), BusinessTime.ZONE);
    }

    public boolean hasRegistration(String targetInstanceId) {
        return !Boolean.FALSE.equals(redisTemplate.hasKey(instanceKey(targetInstanceId)));
    }

    private void verifyLease() {
        String owner = redisTemplate.opsForValue().get(ownerKey(instanceId));
        if (owner == null) {
            // 租约过期后原进程可能重新续租，不能将其标为已重启。
            throw new BizException(ResultEnum.NOT_FOUND, "目标实例租约已失效");
        }
        if (!registrationToken.equals(owner)) {
            monitoringSuspended = true;
            throw startupConflict();
        }
    }

    public String readInstanceSnapshot(String targetInstanceId, UUID expectedStartupId) {
        // 心跳与快照一起读，停机或租约过期后不能继续使用更长 TTL 的上一轮快照。
        List<String> values = redisTemplate.opsForValue().multiGet(List.of(instanceKey(targetInstanceId), SNAPSHOT_KEY_PREFIX + targetInstanceId));
        if (values == null || values.getFirst() == null) {
            return null;
        }
        // 轮询目录到快照请求之间可能发生接管，不能将新进程的值放入旧进程的页签缓存。
        if (expectedStartupId != null && !expectedStartupId.equals(decode(values.getFirst()).getStartupId())) {
            return null;
        }
        return values.get(1);
    }

    public void publishSnapshots(String hostId, String hostSource, String instanceSnapshot) {
        Long result = redisTemplate.execute(PUBLISH_SCRIPT,
                List.of(ownerKey(instanceId), SNAPSHOT_KEY_PREFIX + instanceId, hostSourceKey(hostId, instanceId), hostSourceIndexKey(hostId)),
                registrationToken, instanceSnapshot, hostSource, Long.toString(properties.getSampling().getSnapshotTtlSeconds() * 1000L),
                instanceId);
        if (Long.valueOf(-1).equals(result)) {
            monitoringSuspended = true;
        }
    }

    public static String hostSourceKey(String hostId, String sourceId) {
        return "sm:monitor:snapshot:host-source:" + hostId + ":" + sourceId;
    }

    public static String hostSourceIndexKey(String hostId) {
        return "sm:monitor:snapshot:host-sources:" + hostId;
    }

    private List<String> registrationKeys(String hostId) {
        return List.of(instanceKey(instanceId), ownerKey(instanceId), INDEX_KEY, SNAPSHOT_KEY_PREFIX + instanceId, hostSourceKey(hostId, instanceId));
    }

    /**
     * 在 Spring 停止 SmartLifecycle Bean 前注销实例，确保 LettuceConnectionFactory 此时仍可用。
     * ContextClosedEvent 早于普通 Bean 的销毁回调，不可改回 PreDestroy。
     */
    @EventListener(ContextClosedEvent.class)
    public synchronized void unregister() {
        closing = true;
        monitoringSuspended = true;
        try {
            redisTemplate.execute(RELEASE_SCRIPT, registrationKeys(resolveHostId()), registrationToken, instanceId);
        } catch (Exception exception) {
            log.warn("服务实例注销失败，将等待注册信息按 TTL 自动过期，instanceId={}", instanceId, exception);
        }
    }

    private RegisteredInstance read(String targetInstanceId) {
        try {
            return decode(redisTemplate.opsForValue().get(instanceKey(targetInstanceId)));
        } catch (Exception exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "读取在线实例注册信息失败", exception);
        }
    }

    private RegisteredInstance decode(String json) {
        return json == null ? null : jsonMapper.readValue(json, RegisteredInstance.class);
    }

    private MonitorInstanceVO toVO(RegisteredInstance registeredInstance) {
        MonitorInstanceVO result = new MonitorInstanceVO();
        result.setInstanceId(registeredInstance.getInstanceId());
        result.setHostId(registeredInstance.getHostId());
        result.setApplicationName(registeredInstance.getApplicationName());
        result.setApplicationVersion(registeredInstance.getApplicationVersion());
        result.setLifecycle("ACTIVE");
        result.setOnline(true);
        result.setStartupId(registeredInstance.getStartupId());
        result.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(registeredInstance.getStartTime()), BusinessTime.ZONE));
        result.setLastSeenTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(registeredInstance.getLastSeenTime()), BusinessTime.ZONE));
        result.setCurrent(isCurrent(registeredInstance));
        return result;
    }

    private String instanceKey(String targetInstanceId) {
        return INSTANCE_KEY_PREFIX + targetInstanceId;
    }

    private String ownerKey(String targetInstanceId) {
        return OWNER_KEY_PREFIX + targetInstanceId;
    }

    private String normalizeBaseUrl(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private void validateInternalBaseUrl(String baseUrl) {
        if (baseUrl == null || !(baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "实例内部管理地址必须使用 HTTP 或 HTTPS");
        }
        if (properties.getCluster().isRequireHttps() && !baseUrl.startsWith("https://")) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "生产实例内部管理地址必须使用 HTTPS");
        }
    }

    private String resolveHostId() {
        String configuredHostId = properties.getHostId();
        String candidate = configuredHostId == null || configuredHostId.isBlank()
                ? systemInfo.getOperatingSystem().getNetworkParams().getHostName()
                : configuredHostId.trim();
        if (candidate == null || !candidate.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "监控主机标识格式不合法");
        }
        return candidate.toLowerCase(Locale.ROOT);
    }

    // 租约凭据只写独立的所有者键。滚动更新期间忽略旧心跳携带的凭据，禁止随实例详情再次输出。
    @JsonIgnoreProperties("registrationToken")
    @Data
    public static class RegisteredInstance {
        private UUID startupId;
        private String instanceId;
        private String hostId;
        private String hostName;
        private String osName;
        private String osVersion;
        private String arch;
        private String applicationName;
        private String applicationVersion;
        private String internalBaseUrl;
        private long startTime;
        private long lastSeenTime;
    }
}
