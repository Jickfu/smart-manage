package sm.domain.sys.monitor.cache.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheResultCode;
import com.alicp.jetcache.support.CacheStat;
import com.alicp.jetcache.support.DefaultCacheMonitor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheDefinition;
import sm.domain.sys.base.common.constant.BaseCacheDefinition.LookupType;
import sm.domain.sys.monitor.cache.model.form.CacheEntryKeyForm;
import sm.domain.sys.monitor.cache.model.form.CacheEntryListForm;
import sm.domain.sys.monitor.cache.model.vo.CacheEntryVO;
import sm.domain.sys.monitor.cache.model.vo.CacheOverviewVO;
import sm.domain.sys.monitor.cache.model.vo.CacheRuntimeVO;
import sm.domain.sys.monitor.cache.model.vo.CacheScopeVO;
import sm.domain.sys.monitor.cache.model.vo.CacheValueVO;
import sm.domain.sys.monitor.cache.model.vo.ManagedCacheVO;
import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.time.BusinessTime;

/** 缓存状态和受控管理的唯一公开业务入口。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class CacheService {
    private static final String ALL = "ALL";
    private static final String APPLICATION = "APPLICATION";
    private static final String CACHE = "CACHE";
    private static final String INFRASTRUCTURE = "INFRASTRUCTURE";
    private static final String MONITOR_INSTANCES = "monitor-instances";
    private static final Set<String> SCOPE_TYPES = Set.of(ALL, APPLICATION, CACHE, INFRASTRUCTURE);

    private final CacheHelper cacheHelper;
    private final RedisCacheAccessor redisCacheAccessor;
    private final JsonMapper jsonMapper;

    @Value("${smart-manage.system.runtime.instance-id}")
    private String instanceId;

    public CacheOverviewVO overview() {
        return CacheOverviewVO.builder().instanceId(instanceId)
                .caches(BaseCacheCatalog.ALL.stream().map(this::assembleCache).toList())
                .collectedAt(LocalDateTime.now(BusinessTime.ZONE)).build();
    }

    public CacheRuntimeVO runtime() {
        return redisCacheAccessor.runtime();
    }

    /** 首屏只需目录定义，不枚举 Redis 键或创建 JetCache 实例。 */
    public List<CacheScopeVO> scopeTree() {
        List<CacheScopeVO> applicationCaches = BaseCacheCatalog.ALL.stream()
                .map(definition -> CacheScopeVO.builder().type(CACHE).name(definition.displayName())
                        .resourceKey(definition.name()).description(definition.description())
                        .expireSeconds(Math.toIntExact(definition.expireSeconds())).valueReadable(!definition.sensitiveValue())
                        .lookupType(definition.lookupType().name()).children(List.of()).build())
                .toList();
        List<CacheScopeVO> infrastructure = List.of(
                infrastructureScope("应用实例注册", MONITOR_INSTANCES, "记录在线实例和心跳，供运行监控定位节点"),
                infrastructureScope("登录会话", "login-sessions", "在应用节点间共享用户登录状态"),
                infrastructureScope("验证码", "captchas", "保存滑块挑战和验证通过后的一次性票据"),
                infrastructureScope("密码修改票据", "password-tickets", "在登录时要求修改密码的场景中核验身份"),
                infrastructureScope("临时代登录凭证", "temporary-login", "供管理员临时代登录排查问题"));
        return List.of(CacheScopeVO.builder().type(APPLICATION).name("应用缓存").children(applicationCaches).build(),
                CacheScopeVO.builder().type(INFRASTRUCTURE).name("基础设施缓存").children(infrastructure).build());
    }

    public PageData<CacheEntryVO> listPage(CacheEntryListForm form) {
        String scopeType = normalizeScopeType(form.getScopeType());
        String keyword = normalize(form.getKeyword());
        List<CacheEntryVO> entries = new ArrayList<>();
        if (form.getLogicalKey() != null) {
            if (!CACHE.equals(scopeType) || keyword != null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "精确查询须指定单个应用缓存且不能同时使用关键字");
            }
            appendExactEntry(entries, requireDefinition(form.getResourceKey()), form.getLogicalKey());
        } else if (ALL.equals(scopeType) || APPLICATION.equals(scopeType)) {
            appendApplicationEntries(entries, BaseCacheCatalog.ALL);
        } else if (CACHE.equals(scopeType)) {
            appendApplicationEntries(entries, List.of(requireDefinition(form.getResourceKey())));
        }
        if ((ALL.equals(scopeType) || INFRASTRUCTURE.equals(scopeType))
                && (form.getResourceKey() == null || MONITOR_INSTANCES.equals(form.getResourceKey()))) {
            appendInfrastructureEntries(entries);
        }
        List<CacheEntryVO> filtered = entries.stream()
                .filter(entry -> keyword == null || entry.getKey().toLowerCase(Locale.ROOT).contains(keyword)
                        || entry.getCacheDisplayName().toLowerCase(Locale.ROOT).contains(keyword))
                .sorted(Comparator.comparing(CacheEntryVO::getCacheDisplayName).thenComparing(CacheEntryVO::getKey))
                .toList();
        int from = (int) Math.min((form.getPageNum() - 1L) * form.getPageSize(), filtered.size());
        int to = Math.min(from + form.getPageSize(), filtered.size());
        List<CacheEntryVO> page = List.copyOf(filtered.subList(from, to));
        if (!page.isEmpty()) {
            redisCacheAccessor.loadMetadata(page);
        }
        return PageData.of(filtered.size(), form.getPageNum(), form.getPageSize(), page);
    }

    public CacheValueVO value(CacheEntryKeyForm form) {
        requireRedisEntry(form);
        if (form.getCacheName() != null) {
            return managedValue(requireDefinition(form.getCacheName()), form.getKey());
        }
        String key = form.getKey();
        if (MonitorInstanceRegistry.INDEX_KEY.equals(key)) {
            return redisCacheAccessor.value(key);
        }
        // 仅按注册模型展示心跳，禁止从原始 JSON、损坏数据或旧节点的心跳返回租约凭据。
        byte[] heartbeat = redisCacheAccessor.registeredHeartbeat(key);
        try {
            var instance = jsonMapper.readValue(heartbeat, MonitorInstanceRegistry.RegisteredInstance.class);
            if (instance == null || instance.getInstanceId() == null
                    || !key.equals(MonitorInstanceRegistry.INSTANCE_KEY_PREFIX + instance.getInstanceId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "实例注册信息与缓存条目不匹配");
            }
            return jsonPreview(key, "string", instance);
        } catch (JacksonException exception) {
            throw new BizException(ResultEnum.SERVER_ERROR, "实例注册信息解析失败");
        }
    }

    private static void requireRedisEntry(CacheEntryKeyForm entry) {
        if (entry == null || !"REDIS".equals(entry.getStorage()) || entry.getKey() == null || entry.getKey().isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "缓存条目标识不正确");
        }
    }

    @BizLog(value = "删除应用缓存条目", recordRequest = false, recordResponse = false)
    public long delete(List<CacheEntryKeyForm> entries) {
        if (entries == null || entries.isEmpty() || entries.size() > 100) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单次只能删除 1 至 100 个应用缓存条目");
        }
        List<String> redisKeys = new ArrayList<>();
        for (CacheEntryKeyForm entry : entries) {
            requireRedisEntry(entry);
            BaseCacheDefinition definition = requireDefinition(entry.getCacheName());
            if (!definition.ownsKey(entry.getKey())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "缓存条目与受控缓存不匹配");
            }
            redisKeys.add(entry.getKey());
        }
        return redisCacheAccessor.delete(redisKeys);
    }

    @BizLog("清理应用缓存")
    public void clear(String cacheName) {
        redisCacheAccessor.clear(requireDefinition(cacheName));
    }

    @BizLog("清理全部应用缓存")
    public void clearAll() {
        BaseCacheCatalog.ALL.forEach(redisCacheAccessor::clear);
    }

    private ManagedCacheVO assembleCache(BaseCacheDefinition definition) {
        Cache<Object, Object> cache = cacheHelper.findCache(definition.name());
        if (cache == null) {
            return ManagedCacheVO.builder().name(definition.name()).displayName(definition.displayName())
                    .type(definition.cacheType().name()).description(definition.description())
                    .expireSeconds(definition.expireSeconds()).statisticsAvailable(false)
                    .currentNodeOnly(true).state("NOT_CREATED").build();
        }
        CacheStat statistics = cache.config().getMonitors().stream()
                .filter(DefaultCacheMonitor.class::isInstance).map(DefaultCacheMonitor.class::cast)
                .map(DefaultCacheMonitor::getCacheStat).findFirst().orElse(null);
        long count = statistics == null ? 0 : statistics.getGetCount();
        return ManagedCacheVO.builder().name(definition.name()).displayName(definition.displayName())
                .type(definition.cacheType().name()).description(definition.description())
                .expireSeconds(cache.config().getExpireAfterWriteInMillis() / 1000)
                .statisticsAvailable(statistics != null).currentNodeOnly(true)
                .state(statistics == null ? "UNAVAILABLE" : count == 0 ? "IDLE" : "ACTIVE")
                .statStartedAt(statistics == null ? null : localTime(statistics.getStatStartTime()))
                .statEndedAt(statistics == null ? null : localTime(statistics.getStatEndTime()))
                .getCount(count).hitCount(statistics == null ? 0 : statistics.getGetHitCount())
                .missCount(statistics == null ? 0 : statistics.getGetMissCount())
                .failCount(statistics == null ? 0 : statistics.getGetFailCount())
                .hitRate(statistics == null ? 0 : statistics.hitRate())
                .qps(statistics == null ? 0 : statistics.qps())
                .averageGetTime(statistics == null ? 0 : statistics.avgGetTime()).build();
    }

    private void appendExactEntry(List<CacheEntryVO> entries, BaseCacheDefinition definition, String logicalKey) {
        // 精确查询按业务原值构造物理键。空值、格式错误或未命中都不能退回前缀扫描。
        if (definition.lookupType() == LookupType.FIXED || !definition.logicalKey().test(logicalKey)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "逻辑键与应用缓存的查询规则不匹配");
        }
        String key = definition.name() + logicalKey;
        if (redisCacheAccessor.exists(key)) {
            entries.add(applicationEntry(key, definition));
        }
    }

    private void appendApplicationEntries(List<CacheEntryVO> entries, List<BaseCacheDefinition> definitions) {
        for (String key : redisCacheAccessor.scanKeys(definitions)) {
            BaseCacheDefinition definition = definitions.stream()
                    .filter(item -> item.ownsKey(key)).findFirst().orElse(null);
            if (definition != null) {
                entries.add(applicationEntry(key, definition));
            }
        }
    }

    private CacheEntryVO applicationEntry(String key, BaseCacheDefinition definition) {
        return toEntry(key, definition.name(), definition.displayName(), !definition.sensitiveValue());
    }

    private void appendInfrastructureEntries(List<CacheEntryVO> entries) {
        redisCacheAccessor.monitorInstanceKeys().forEach(key -> entries.add(toEntry(key, null, "应用实例注册", true)));
    }

    private CacheEntryVO toEntry(String key, String cacheName,
            String displayName, boolean readable) {
        return CacheEntryVO.builder().identity("REDIS|" + (cacheName == null ? "" : cacheName) + "|" + key)
                .storage("REDIS").cacheName(cacheName).cacheDisplayName(displayName).key(key)
                .valueReadable(readable).currentNodeOnly(false).build();
    }

    private CacheValueVO managedValue(BaseCacheDefinition definition, String physicalKey) {
        if (definition.sensitiveValue()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "安全敏感缓存不允许查看 Value");
        }
        if (!definition.ownsKey(physicalKey)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "应用缓存 Key 格式不正确");
        }
        Cache<Object, Object> cache = cacheHelper.findCache(definition.name());
        if (cache == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "缓存实例尚未创建");
        }
        // get 会将读取异常也转换为 null。预览必须区分键过期与临时故障，避免误报条目已删除。
        var result = cache.GET(physicalKey.substring(definition.name().length()));
        CacheResultCode code = result.getResultCode();
        if (code == CacheResultCode.NOT_EXISTS || code == CacheResultCode.EXPIRED) {
            throw new BizException(ResultEnum.NOT_FOUND, "缓存条目不存在");
        }
        if (code != CacheResultCode.SUCCESS) {
            throw new BizException(ResultEnum.SERVER_ERROR, "缓存读取失败，请稍后重试");
        }
        return jsonPreview(physicalKey, "object", result.getValue());
    }

    private CacheValueVO jsonPreview(String key, String type, Object value) {
        // 目录中的系统参数是 Map，基础资料选项是 List，序列化前先限制顶层条数。
        Object sample = value;
        if (value instanceof List<?> list && list.size() > CachePreview.MAX_ITEMS) {
            sample = list.subList(0, CachePreview.MAX_ITEMS);
        } else if (value instanceof Map<?, ?> map && map.size() > CachePreview.MAX_ITEMS) {
            Map<Object, Object> subset = new LinkedHashMap<>();
            for (var entry : map.entrySet()) {
                subset.put(entry.getKey(), entry.getValue());
                if (subset.size() == CachePreview.MAX_ITEMS) {
                    break;
                }
            }
            sample = subset;
        }
        try {
            CachePreview preview = new CachePreview();
            preview.addJson(jsonMapper, sample);
            return preview.result(key, type, sample != value);
        } catch (JacksonException exception) {
            throw new BizException(ResultEnum.SERVER_ERROR, "缓存值序列化失败");
        }
    }

    private CacheScopeVO infrastructureScope(String name, String resourceKey, String description) {
        boolean indexed = MONITOR_INSTANCES.equals(resourceKey);
        return CacheScopeVO.builder().type(INFRASTRUCTURE).name(name).resourceKey(resourceKey)
                .description(description).valueReadable(indexed).lookupType(indexed ? "INDEX" : "CATEGORY_ONLY")
                .children(List.of()).build();
    }

    private BaseCacheDefinition requireDefinition(String name) {
        if (name == null || name.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不允许管理基础设施或未登记缓存");
        }
        BaseCacheDefinition definition = BaseCacheCatalog.BY_NAME.get(name);
        if (definition == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不允许管理该缓存");
        }
        return definition;
    }

    private String normalizeScopeType(String value) {
        String normalized = value == null || value.isBlank() ? ALL : value.trim().toUpperCase(Locale.ROOT);
        if (!SCOPE_TYPES.contains(normalized)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "缓存范围不合法");
        }
        return normalized;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private LocalDateTime localTime(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), BusinessTime.ZONE);
    }
}
