package sm.domain.sys.base.sysparam.service;

import java.util.Map;

import com.alicp.jetcache.anno.Cached;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysParamServiceTests {

    @Test
    void integerSnapshotReadsOnceParsesOnDemandAndRefreshesForTheNextOperation() {
        var accessor = mock(SysParamCacheAccessor.class);
        when(accessor.getAll()).thenReturn(Map.of("window", " 5 ", "duration", "invalid", "blank", " "))
                .thenReturn(Map.of("window", "10"));
        var service = new SysParamService(mock(SysParamMapper.class), mock(SysParamTxService.class),
                mock(RegistrationPolicyAdminService.class), accessor,
                new sm.domain.sys.base.feature.service.FeatureReferenceService(mock(FeatureMapper.class)));

        var first = service.integerSnapshot();
        assertEquals(5, first.apply("window"));
        assertNull(first.apply("missing"));
        assertNull(first.apply("blank"));
        var exception = assertThrows(BizException.class, () -> first.apply("duration"));
        assertEquals(ResultEnum.CONFIG_ERROR.getCode(), exception.getCode());
        verify(accessor).getAll();

        assertEquals(10, service.integerSnapshot().apply("window"));
        assertEquals(5, first.apply("window"));
        verify(accessor, times(2)).getAll();
    }

    @Test
    void cacheAccessorMustRemainAnAnnotatedSpringProxyBoundary() throws NoSuchMethodException {
        assertNotNull(SysParamCacheAccessor.class.getAnnotation(Component.class));
        Cached annotation = SysParamCacheAccessor.class.getMethod("getAll").getAnnotation(Cached.class);
        assertNotNull(annotation);
        assertEquals(BaseCacheCatalog.SYS_PARAM.name(), annotation.name());
        assertEquals(BaseCacheCatalog.SYS_PARAM.cacheType(), annotation.cacheType());
        assertEquals(BaseCacheCatalog.SYS_PARAM.expireSeconds(), annotation.timeUnit().toSeconds(annotation.expire()));
    }

    @Test
    void readsIntegerThroughCacheAccessor() {
        SysParamCacheAccessor cacheAccessor = mock(SysParamCacheAccessor.class);
        when(cacheAccessor.getAll()).thenReturn(Map.of("SCRIPT_CONSOLE_TIMEOUT_SECONDS", "45"));
        SysParamService service = new SysParamService(
                mock(SysParamMapper.class), mock(SysParamTxService.class), mock(RegistrationPolicyAdminService.class), cacheAccessor,
                new sm.domain.sys.base.feature.service.FeatureReferenceService(mock(FeatureMapper.class)));

        Integer value = service.getInt("SCRIPT_CONSOLE_TIMEOUT_SECONDS");

        assertEquals(45, value);
        verify(cacheAccessor).getAll();
    }
}
