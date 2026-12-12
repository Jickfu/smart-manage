package sm.domain.sys.monitor.cache.service;

import java.util.List;
import java.util.Map;

import com.alicp.jetcache.Cache;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.monitor.cache.model.form.CacheEntryKeyForm;
import sm.domain.sys.monitor.cache.model.form.CacheEntryListForm;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.argThat;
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
        assertEquals(List.of("用户信息", "系统参数", "基础数据选项"),
                tree.getFirst().getChildren().stream().map(item -> item.getName()).toList());
    }

    @Test
    void applicationListScansOnlyRegisteredPrefixesAndLoadsMetadataAfterFilteringAndSorting() {
        when(redisCacheAccessor.scanKeys(any())).thenReturn(List.of(
                BaseCacheName.SYS_PARAM + "3", BaseCacheName.USER_INFO + "1",
                BaseCacheName.SYS_PARAM + "2", BaseCacheName.SYS_PARAM + "1"));
        CacheEntryListForm form = form("APPLICATION");
        form.setKeyword("系统参数");
        form.setPageNum(2);
        form.setPageSize(1);

        var result = service.listPage(form);

        assertEquals(3, result.getTotal());
        assertEquals(List.of(BaseCacheName.SYS_PARAM + "2"),
                result.getRecords().stream().map(item -> item.getKey()).toList());
        verify(redisCacheAccessor).scanKeys(argThat(prefixes -> prefixes.size() == 3 && !prefixes.contains("")));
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
    @SuppressWarnings("unchecked")
    void managedValueUsesExistingCacheWithoutCreatingIt() {
        Cache<Object, Object> cache = mock(Cache.class);
        when(cacheHelper.findCache(BaseCacheName.SYS_PARAM)).thenReturn(cache);
        when(cache.get("all")).thenReturn(Map.of("timeout", "30"));
        CacheEntryKeyForm form = new CacheEntryKeyForm();
        form.setStorage("REDIS");
        form.setCacheName(BaseCacheName.SYS_PARAM);
        form.setKey(BaseCacheName.SYS_PARAM + "all");

        assertEquals("object", service.value(form).getType());
        verify(cacheHelper, never()).getCache(any(), any(), anyLong());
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
