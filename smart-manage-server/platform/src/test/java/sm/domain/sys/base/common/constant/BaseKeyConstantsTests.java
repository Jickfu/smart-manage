package sm.domain.sys.base.common.constant;

import com.alicp.jetcache.anno.Cached;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.basicdata.service.BasicDataService;
import sm.domain.sys.base.user.service.UserCacheAccessor;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BaseKeyConstantsTests {

    @Test
    void perKeyCachesUseTheSameDefinitionForReadsAndInvalidation() throws NoSuchMethodException {
        assertCacheMatches(BaseCacheCatalog.USER_INFO, UserCacheAccessor.class.getMethod("requireUser", Long.class).getAnnotation(Cached.class));
        assertCacheMatches(BaseCacheCatalog.BASIC_DATA_OPTIONS, BasicDataService.class.getMethod("getOptionsByNumber", String.class).getAnnotation(Cached.class));
    }

    private void assertCacheMatches(BaseCacheDefinition definition, Cached annotation) {
        assertEquals(definition.name(), annotation.name());
        assertEquals(definition.cacheType(), annotation.cacheType());
        assertEquals(definition.expireSeconds(), annotation.timeUnit().toSeconds(annotation.expire()));
    }

    @Test
    void keyNamesMustKeepSystemBaseApplicationPrefix() {
        assertEquals("sys:base:", BaseKeyPrefix.VALUE);
        assertEquals("sys:base:user-info", BaseCacheName.USER_INFO);
        assertEquals("sys:base:sys-param", BaseCacheName.SYS_PARAM);
        assertEquals("sys:base:basic-data-options", BaseCacheName.BASIC_DATA_OPTIONS);
        assertEquals("sys:base:password-change:", BaseRedisKey.PASSWORD_CHANGE_TICKET);
    }
}
