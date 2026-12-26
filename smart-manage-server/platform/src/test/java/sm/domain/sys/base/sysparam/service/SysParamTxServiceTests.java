package sm.domain.sys.base.sysparam.service;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheResult;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.domain.sys.base.sysparam.model.BuiltinIntegerParameter;
import sm.domain.sys.base.sysparam.model.entity.SysParamEntity;
import sm.domain.sys.base.sysparam.model.form.SysParamSaveForm;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysParamTxServiceTests {
    @SuppressWarnings("unchecked")
    private final Cache<Object, Object> cache = mock(Cache.class);

    private CacheHelper configuredCaches() {
        var caches = mock(CacheHelper.class);
        var definition = BaseCacheCatalog.SYS_PARAM;
        when(caches.getCache(definition.name(), definition.cacheType(), definition.expireSeconds())).thenReturn(cache);
        when(cache.REMOVE(BaseCacheName.ALL_KEY)).thenReturn(CacheResult.SUCCESS_WITHOUT_MSG);
        return caches;
    }

    @Test
    void consoleLimitsUseThePersistedCodeAndTheSameRulesOnReadAndWrite() {
        var mapper = mock(SysParamMapper.class);
        var entity = new SysParamEntity();
        entity.setId(1L);
        entity.setVersion(0);
        entity.setIsSystem(true);
        when(mapper.selectById(1L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);
        var service = new SysParamTxService(mapper, mock(sm.domain.sys.base.feature.service.FeatureReferenceService.class),
                mock(OrgReferenceReader.class), configuredCaches());
        var form = new SysParamSaveForm();
        form.setId(1L);
        form.setVersion(0);
        form.setNumber("OTHER");
        for (BuiltinIntegerParameter parameter : new BuiltinIntegerParameter[]{BuiltinIntegerParameter.SQL_MAX_ROWS,
                BuiltinIntegerParameter.SCRIPT_TIMEOUT, BuiltinIntegerParameter.SCRIPT_MAX_SOURCE, BuiltinIntegerParameter.SCRIPT_MAX_OUTPUT}) {
            entity.setNumber(parameter.number());
            for (int invalid : new int[]{parameter.minimum() - 1, parameter.maximum() + 1}) {
                form.setValue(String.valueOf(invalid));
                assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
                assertEquals(ResultEnum.CONFIG_ERROR.getCode(), assertThrows(BizException.class, () -> parameter.read(number -> invalid)).getCode());
            }
            form.setValue("1.1");
            assertThrows(BizException.class, () -> service.save(form));
            for (int valid : new int[]{parameter.minimum(), parameter.maximum()}) {
                form.setValue(String.valueOf(valid));
                assertEquals(1L, service.save(form));
                assertEquals(valid, parameter.read(number -> valid));
            }
            form.setValue(null);
            assertEquals(1L, service.save(form));
            assertEquals("", entity.getValue());
            assertEquals(parameter.defaultValue(), parameter.read(number -> null));
        }
        verify(cache, times(12)).REMOVE(BaseCacheName.ALL_KEY);
    }

    @Test
    void loginProtectionParametersRejectInvalidNumbersBeforePersisting() {
        var mapper = mock(SysParamMapper.class);
        var entity = new sm.domain.sys.base.sysparam.model.entity.SysParamEntity();
        entity.setId(2L);
        entity.setVersion(0);
        entity.setIsSystem(true);
        when(mapper.selectById(2L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);
        var service = new SysParamTxService(mapper, mock(sm.domain.sys.base.feature.service.FeatureReferenceService.class),
                mock(OrgReferenceReader.class), configuredCaches());
        var form = new SysParamSaveForm();
        form.setId(2L);
        form.setVersion(0);
        form.setNumber("OTHER");
        for (String number : new String[]{"LOGIN_CAPTCHA_MIN_INTERVAL_MILLIS", "LOGIN_ACCOUNT_MAX_FAILURES",
                "LOGIN_IP_BLOCK_MINUTES", "PASSWORD_EMAIL_CODE_EXPIRE_MINUTES"}) {
            entity.setNumber(number);
            for (String value : new String[]{null, "", "0", "-1", "10.5", "2147483648", "invalid"}) {
                form.setValue(value);
                assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
            }
            form.setValue(" 15 ");
            assertEquals(2L, service.save(form));
        }
        verify(cache, times(4)).REMOVE(BaseCacheName.ALL_KEY);
    }

    @Test
    void pollingIntervalValidationUsesPersistedSystemNumber() {
        SysParamMapper mapper = mock(SysParamMapper.class);
        var entity = new sm.domain.sys.base.sysparam.model.entity.SysParamEntity();
        entity.setId(1L);
        entity.setNumber("INBOX_POLL_INTERVAL_SECONDS");
        entity.setVersion(0);
        entity.setIsSystem(true);
        when(mapper.selectById(1L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);
        var service = new SysParamTxService(mapper, new sm.domain.sys.base.feature.service.FeatureReferenceService(mock(FeatureMapper.class)),
                mock(OrgReferenceReader.class), configuredCaches());
        var form = new SysParamSaveForm();
        form.setId(1L);
        form.setVersion(0);
        form.setNumber("OTHER");
        for (String value : new String[]{"", "-1", "1", "9", "10.5", "2147484", "invalid"}) {
            form.setValue(value);
            assertThrows(BizException.class, () -> service.save(form));
        }
        for (String value : new String[]{"0", "10", "60", "2147483"}) {
            form.setValue(value);
            assertEquals(1L, service.save(form));
        }
        verify(cache, times(4)).REMOVE(BaseCacheName.ALL_KEY);
    }

    @Test
    void rejectsDuplicateNumberBeforePersistence() {
        SysParamMapper mapper = mock(SysParamMapper.class);
        when(mapper.selectCount(any())).thenReturn(1L);
        SysParamSaveForm form = new SysParamSaveForm();
        form.setNumber("DUPLICATE");
        form.setName("重复参数");

        assertThrows(BizException.class, () -> new SysParamTxService(mapper,
                new sm.domain.sys.base.feature.service.FeatureReferenceService(mock(FeatureMapper.class)), mock(OrgReferenceReader.class), mock(CacheHelper.class))
                .save(form));
    }

    @Test
    void rejectsUnknownFeatureBeforePersistence() {
        SysParamMapper mapper = mock(SysParamMapper.class);
        FeatureMapper featureMapper = mock(FeatureMapper.class);
        when(mapper.selectCount(any())).thenReturn(0L);
        SysParamSaveForm form = new SysParamSaveForm();
        form.setNumber("CUSTOM_PARAM");
        form.setName("自定义参数");
        form.setFeatureId(99L);

        BizException exception = assertThrows(BizException.class,
                () -> new SysParamTxService(mapper,
                        new sm.domain.sys.base.feature.service.FeatureReferenceService(featureMapper), mock(OrgReferenceReader.class), mock(CacheHelper.class)).save(form));

        assertEquals(ResultEnum.NOT_FOUND.getCode(), exception.getCode());
    }
}
