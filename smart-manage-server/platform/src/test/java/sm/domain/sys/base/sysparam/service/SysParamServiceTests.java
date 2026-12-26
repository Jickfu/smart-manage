package sm.domain.sys.base.sysparam.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;

import com.alicp.jetcache.anno.Cached;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.domain.sys.base.sysparam.model.BuiltinIntegerParameter;
import sm.domain.sys.base.sysparam.model.entity.SysParamEntity;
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
    void integerDefaultsMatchPlatformSeedsAndAreOnlyProvidedForSystemRows() throws Exception {
        var mapper = mock(SysParamMapper.class);
        var service = new SysParamService(mapper, mock(SysParamTxService.class), mock(RegistrationPolicyAdminService.class),
                mock(SysParamCacheAccessor.class), mock(sm.domain.sys.base.feature.service.FeatureReferenceService.class));
        var entity = new SysParamEntity();
        entity.setIsSystem(true);
        when(mapper.selectById(1L)).thenReturn(entity);
        var baseline = Files.readString(Path.of("src/main/resources/db/platform/migration/V2__system_data.sql"));
        var seeds = Pattern.compile("INSERT INTO public\\.t_sys_param VALUES \\(\\d+, '([A-Z_]+)', '[^']+', '(\\d+)'").matcher(baseline);
        int checked = 0;
        while (seeds.find()) {
            String number = seeds.group(1);
            entity.setNumber(number);
            BuiltinIntegerParameter rule = service.detail(1L).getIntegerRule();
            assertNotNull(rule, number);
            assertEquals(Integer.parseInt(seeds.group(2)), rule.defaultValue(), number);
            rule.validateBeforeSave(seeds.group(2));
            checked++;
        }
        assertEquals(19, checked);
        entity.setIsSystem(false);
        assertNull(service.detail(1L).getIntegerRule());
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
