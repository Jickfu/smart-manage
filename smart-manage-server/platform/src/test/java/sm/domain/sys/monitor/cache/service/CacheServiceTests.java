package sm.domain.sys.monitor.cache.service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheGetResult;
import com.alicp.jetcache.CacheResultCode;
import com.alicp.jetcache.CacheValueHolder;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.exc.InvalidNullException;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.monitor.cache.model.form.CacheEntryKeyForm;
import sm.domain.sys.monitor.cache.model.form.CacheEntryListForm;
import sm.domain.sys.monitor.cache.model.vo.CacheScopeVO;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;
import sm.system.response.ResultEnum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CacheServiceTests {
    private final CacheHelper cacheHelper = mock(CacheHelper.class);
    private final RedisCacheAccessor redisCacheAccessor = mock(RedisCacheAccessor.class);
    private final CacheService service = new CacheService(
            cacheHelper, redisCacheAccessor, JsonMapper.builder().build());

    @Test
    void overviewMustNotCreateCacheInstances() {
        service.overview();

        verify(cacheHelper, times(3)).findCache(any());
        verify(cacheHelper, never()).getCache(any(), any(), anyLong());
    }

    @Test
    void scopeTreeOnlyContainsRegisteredResources() {
        var tree = service.scopeTree();

        assertEquals(List.of("应用缓存", "基础设施缓存"), tree.stream().map(item -> item.getName()).toList());
        var caches = tree.getFirst().getChildren();
        assertThat(caches).extracting(CacheScopeVO::getName).containsExactly("用户信息", "系统参数", "基础数据选项");
        assertThat(caches).extracting(CacheScopeVO::getLookupType).containsExactly("USER_ID", "FIXED", "CATEGORY_NUMBER");
        assertThat(caches).extracting(CacheScopeVO::getValueReadable).containsExactly(false, true, true);
        for (var cache : caches) {
            var definition = BaseCacheCatalog.BY_NAME.get(cache.getResourceKey());
            assertEquals(definition.description(), cache.getDescription());
            assertEquals(definition.expireSeconds(), cache.getExpireSeconds().longValue());
        }
        var infrastructure = tree.getLast().getChildren();
        assertThat(infrastructure).extracting(CacheScopeVO::getLookupType)
                .containsExactly("INDEX", "CATEGORY_ONLY", "CATEGORY_ONLY", "CATEGORY_ONLY", "CATEGORY_ONLY");
        assertThat(infrastructure).extracting(CacheScopeVO::getValueReadable).containsExactly(true, false, false, false, false);
        assertThat(infrastructure).allSatisfy(item -> assertThat(item.getDescription()).isNotBlank());
        verifyNoInteractions(cacheHelper, redisCacheAccessor);
    }

    @Test
    void exactLookupPreservesLiteralCategoryNumberAndFullUserIdWithoutScanning() {
        for (var query : List.of(exact(BaseCacheName.BASIC_DATA_OPTIONS, "Dept*A[1]"),
                exact(BaseCacheName.USER_INFO, "9007199254740993123"))) {
            String key = query.getResourceKey() + query.getLogicalKey();
            when(redisCacheAccessor.exists(key)).thenReturn(true);
            var result = service.listPage(query);
            assertEquals(1, result.getTotal());
            var entry = result.getRecords().getFirst();
            assertEquals(key, entry.getKey());
            assertEquals(query.getResourceKey(), entry.getCacheName());
            assertEquals(BaseCacheName.BASIC_DATA_OPTIONS.equals(query.getResourceKey()), entry.isValueReadable());
            verify(redisCacheAccessor).exists(key);
            verify(redisCacheAccessor).loadMetadata(result.getRecords());
        }
        verifyNoMoreInteractions(redisCacheAccessor);
        verifyNoInteractions(cacheHelper);
    }

    @Test
    void exactMissNeverScansOrReadsMetadata() {
        var query = exact(BaseCacheName.BASIC_DATA_OPTIONS, "字".repeat(63) + "😀");
        var result = service.listPage(query);
        assertEquals(0, result.getTotal());
        assertThat(result.getRecords()).isEmpty();
        verify(redisCacheAccessor).exists(BaseCacheName.BASIC_DATA_OPTIONS + query.getLogicalKey());
        verifyNoMoreInteractions(redisCacheAccessor);
    }

    @Test
    void onlyAnOmittedLogicalKeyAllowsBrowsing() {
        var mapper = JsonMapper.builder().build();
        String category = "\"scopeType\":\"CACHE\",\"resourceKey\":\"" + BaseCacheName.USER_INFO + "\"";
        assertThrows(InvalidNullException.class, () -> mapper.readValue(
                "{" + category + ",\"logicalKey\":null}", CacheEntryListForm.class));
        verifyNoInteractions(redisCacheAccessor);

        service.listPage(mapper.readValue("{" + category + "}", CacheEntryListForm.class));
        verify(redisCacheAccessor).scanKeys(List.of(BaseCacheCatalog.USER_INFO));
    }

    @Test
    void malformedOrAmbiguousExactQueriesCannotFallBackToBrowsing() {
        var mixed = exact(BaseCacheName.USER_INFO, "42");
        mixed.setKeyword("用户");
        var all = exact(BaseCacheName.USER_INFO, "42");
        all.setScopeType("ALL");
        for (var query : List.of(mixed, all, exact("monitor-instances", "1"), exact(BaseCacheName.SYS_PARAM, "all"),
                exact(BaseCacheName.USER_INFO, "1*"), exact(BaseCacheName.USER_INFO, "1".repeat(20)),
                exact(BaseCacheName.BASIC_DATA_OPTIONS, ""), exact(BaseCacheName.BASIC_DATA_OPTIONS, " "),
                exact(BaseCacheName.BASIC_DATA_OPTIONS, "字".repeat(65)))) {
            var error = assertThrows(BizException.class, () -> service.listPage(query));
            assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());
        }
        verifyNoInteractions(redisCacheAccessor, cacheHelper);
    }

    private CacheEntryListForm exact(String cacheName, String logicalKey) {
        var query = form("CACHE");
        query.setResourceKey(cacheName);
        query.setLogicalKey(logicalKey);
        return query;
    }

    @Test
    void applicationListScansOnlyRegisteredPrefixesAndLoadsMetadataAfterFilteringAndSorting() {
        when(redisCacheAccessor.scanKeys(any())).thenReturn(List.of(
                BaseCacheName.USER_INFO + "3", BaseCacheName.SYS_PARAM + "all",
                BaseCacheName.USER_INFO + "2", BaseCacheName.USER_INFO + "1", BaseCacheName.USER_INFO + "-extra"));
        CacheEntryListForm form = form("APPLICATION");
        form.setKeyword("用户信息");
        form.setPageNum(2);
        form.setPageSize(1);

        var result = service.listPage(form);

        assertEquals(3, result.getTotal());
        assertEquals(List.of(BaseCacheName.USER_INFO + "2"),
                result.getRecords().stream().map(item -> item.getKey()).toList());
        verify(redisCacheAccessor).scanKeys(BaseCacheCatalog.ALL);
        verify(redisCacheAccessor).loadMetadata(result.getRecords());
        verifyNoMoreInteractions(redisCacheAccessor);
    }

    @Test
    void sensitiveInfrastructureCategoryDoesNotScanRedis() {
        CacheEntryListForm form = form("INFRASTRUCTURE");
        form.setResourceKey("login-sessions");

        assertEquals(0, service.listPage(form).getTotal());

        verifyNoInteractions(redisCacheAccessor);
    }

    @Test
    void clearOnlyTargetsTheSelectedApplicationCache() {
        for (String invalid : List.of("monitor-instances", "login-sessions", BaseCacheName.USER_INFO + "*", "")) {
            assertThrows(BizException.class, () -> service.clear(invalid));
        }
        verifyNoInteractions(redisCacheAccessor);
        for (var definition : BaseCacheCatalog.ALL) {
            service.clear(definition.name());
            verify(redisCacheAccessor).clear(definition);
        }
        verifyNoMoreInteractions(redisCacheAccessor);
    }

    @Test
    @SuppressWarnings("unchecked")
    void managedValueUsesExistingCacheWithoutCreatingIt() {
        Cache<Object, Object> cache = mock(Cache.class);
        when(cacheHelper.findCache(BaseCacheName.SYS_PARAM)).thenReturn(cache);
        when(cache.GET("all")).thenReturn(hit(Map.of("timeout", "30")));
        CacheEntryKeyForm form = new CacheEntryKeyForm();
        form.setStorage("REDIS");
        form.setCacheName(BaseCacheName.SYS_PARAM);
        form.setKey(BaseCacheName.SYS_PARAM + "all");

        assertEquals("object", service.value(form).getType());
        verify(cacheHelper, never()).getCache(any(), any(), anyLong());
    }

    @Test
    @SuppressWarnings("unchecked")
    void managedPreviewDistinguishesMissingEntriesFromRedisFailures() {
        Cache<Object, Object> cache = mock(Cache.class);
        when(cacheHelper.findCache(BaseCacheName.SYS_PARAM)).thenReturn(cache);
        when(cache.GET("all")).thenReturn(CacheGetResult.NOT_EXISTS_WITHOUT_MSG)
                .thenReturn(CacheGetResult.EXPIRED_WITHOUT_MSG)
                .thenReturn(new CacheGetResult<>(new IllegalStateException("internal error")));
        var form = entry(BaseCacheName.SYS_PARAM, BaseCacheName.SYS_PARAM + "all");
        for (var expected : List.of(ResultEnum.NOT_FOUND, ResultEnum.NOT_FOUND, ResultEnum.SERVER_ERROR)) {
            var error = assertThrows(BizException.class, () -> service.value(form));
            assertThat(error.getCode()).isEqualTo(expected.getCode());
            assertThat(error.getMessage()).doesNotContain("internal error");
        }
    }

    private CacheGetResult<Object> hit(Object value) {
        return new CacheGetResult<>(CacheResultCode.SUCCESS, null, new CacheValueHolder<>(value, 60000));
    }

    @Test
    void invalidOrUnregisteredEntriesCannotFallBackToRawRedis() {
        var valid = entry(BaseCacheName.SYS_PARAM, BaseCacheName.SYS_PARAM + "all");
        var unknown = entry("other", "sm:monitor:instances");
        var neighbor = entry(BaseCacheName.SYS_PARAM, BaseCacheName.SYS_PARAM + "all:backup");
        var local = entry(null, "sm:monitor:instances");
        local.setStorage("LOCAL");
        for (var invalid : Arrays.asList(unknown, neighbor, local, null)) {
            assertThrows(BizException.class, () -> service.value(invalid));
            assertThrows(BizException.class, () -> service.delete(Arrays.asList(valid, invalid)));
        }
        assertThrows(BizException.class, () -> service.value(entry(BaseCacheName.USER_INFO, BaseCacheName.USER_INFO + "1")));
        verifyNoInteractions(cacheHelper, redisCacheAccessor);
    }

    @Test
    void heartbeatPreviewOnlyReturnsTheMatchingPublicModel() {
        String key = "sm:monitor:instance:demo";
        var heartbeat = entry(null, key);
        when(redisCacheAccessor.registeredHeartbeat(key))
                .thenReturn("{\"instanceId\":\"demo\",\"registrationToken\":\"old-lease\"}".getBytes(StandardCharsets.UTF_8))
                .thenReturn("{\"instanceId\":\"different\"}".getBytes(StandardCharsets.UTF_8))
                .thenReturn("{".getBytes(StandardCharsets.UTF_8));

        assertThat(service.value(heartbeat).getItems().getFirst().getValue())
                .contains("demo").doesNotContain("registrationToken", "old-lease");
        assertThrows(BizException.class, () -> service.value(heartbeat));
        assertThrows(BizException.class, () -> service.value(heartbeat));
        verify(redisCacheAccessor, never()).value(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void managedPreviewHonorsItemAndUtf8LimitsWithoutChangingTheCachedObject() {
        Cache<Object, Object> cache = mock(Cache.class);
        when(cacheHelper.findCache(BaseCacheName.SYS_PARAM)).thenReturn(cache);
        var values = new LinkedHashMap<String, String>();
        for (int index = 0; index < 101; index++) {
            values.put("param" + index, "内容");
        }
        when(cache.GET("all")).thenReturn(hit(values));
        var form = entry(BaseCacheName.SYS_PARAM, BaseCacheName.SYS_PARAM + "all");
        var sample = service.value(form);
        assertThat(sample.isTruncated()).isTrue();
        assertThat(sample.getItems().getFirst().getValue()).contains("param99").doesNotContain("param100");
        assertThat(values).hasSize(101);

        values.clear();
        values.put("param", "中".repeat(100000));
        var large = service.value(form);
        assertThat(large.isTruncated()).isTrue();
        assertThat(large.getItems().getFirst().getValue().getBytes(StandardCharsets.UTF_8).length)
                .isBetween(65534, 65536);
    }

    private CacheEntryKeyForm entry(String name, String key) {
        var form = new CacheEntryKeyForm();
        form.setStorage("REDIS");
        form.setCacheName(name);
        form.setKey(key);
        return form;
    }

    @Test
    void infrastructureValueWithoutCacheNameUsesRawRedisAccessor() {
        CacheEntryKeyForm form = new CacheEntryKeyForm();
        form.setStorage("REDIS");
        form.setKey("sm:monitor:instances");

        service.value(form);

        verify(redisCacheAccessor).value("sm:monitor:instances");
    }

    @Test
    void deletingInfrastructureKeyIsRejected() {
        CacheEntryKeyForm form = new CacheEntryKeyForm();
        form.setStorage("REDIS");
        form.setKey("sm:monitor:instances");

        assertThrows(BizException.class, () -> service.delete(List.of(form)));
        verify(redisCacheAccessor, never()).delete(any());
    }

    private CacheEntryListForm form(String scopeType) {
        CacheEntryListForm form = new CacheEntryListForm();
        form.setPageNum(1);
        form.setPageSize(20);
        form.setScopeType(scopeType);
        return form;
    }
}
