package sm.domain.sys.base.app.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AppTxServiceTests {
    @Test
    void mixedBatchChecksDevelopmentOwnershipOnceAndRoutesTheEntireCommandToAdministratorAuthorization() {
        var mapper = mock(AppMapper.class);
        var writer = mock(AppWriter.class);
        var development = mock(AppDevelopmentService.class);
        var service = new AppTxService(mapper, writer, development);
        var targets = List.of(31L, 32L);
        when(mapper.anyManaged(targets)).thenReturn(true);

        service.updateEnabled(List.of(31L, 32L, 31L), true);

        verify(mapper).anyManaged(targets);
        verifyNoMoreInteractions(mapper);
        verify(development).updateEnabled(targets, true);
        verifyNoInteractions(writer);
    }

    @ParameterizedTest
    @ValueSource(strings = {"home", " apps ", "builtin:inbox"})
    void headerTabNumbersCannotBeUsedByNewApplications(String number) {
        var mapper = mock(AppMapper.class);
        var form = new AppSaveForm();
        form.setNumber(number);
        form.setDomainId(1L);
        form.setName("测试应用");
        var error = assertThrows(BizException.class, () -> new AppTxService(mapper, new AppWriter(mapper, mock(sm.domain.sys.development.common.ApplicationUseCheck.class), mock(sm.system.security.context.CurrentUserContext.class)), mock(AppDevelopmentService.class)).save(form));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void changingNameOrDomainMustPreserveAppNumber() {
        var mapper = mock(AppMapper.class);
        var service = new AppTxService(mapper, new AppWriter(mapper, mock(sm.domain.sys.development.common.ApplicationUseCheck.class), mock(sm.system.security.context.CurrentUserContext.class)), mock(AppDevelopmentService.class));
        var app = new AppEntity();
        app.setId(31L);
        app.setNumber("base");
        app.setDomainId(1L);
        app.setVersion(2);
        when(mapper.selectForUpdate(app.getId())).thenReturn(app);
        when(mapper.updateById(app)).thenReturn(1);

        var form = new AppSaveForm();
        form.setId(app.getId());
        form.setVersion(app.getVersion());
        form.setDomainId(2L);
        form.setName("基础配置");
        form.setNumber("renamed");
        var error = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());
        verify(mapper, never()).updateById(app);

        form.setNumber("base");
        assertEquals(31L, service.save(form));
        verify(mapper).updateById(app);
        assertEquals("基础配置", app.getName());
        assertEquals(2L, app.getDomainId());
        assertEquals("base", app.getNumber());
    }
}
