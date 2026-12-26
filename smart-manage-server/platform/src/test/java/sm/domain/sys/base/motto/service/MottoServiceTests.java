package sm.domain.sys.base.motto.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.motto.converter.MottoConverter;
import sm.domain.sys.base.motto.mapper.MottoMapper;
import sm.domain.sys.base.motto.model.form.MottoDeleteForm;
import sm.domain.sys.base.motto.model.form.MottoListForm;
import sm.domain.sys.base.motto.model.form.MottoSaveForm;
import sm.system.aop.log.BizLogAspect;
import sm.system.aop.log.OperateLogWriter;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.system.web.ClientIpResolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MottoServiceTests {
    private final MottoMapper mapper = mock(MottoMapper.class);
    private final MottoConverter converter = mock(MottoConverter.class);
    private final MottoTxService transaction = mock(MottoTxService.class);
    private final MottoService service = new MottoService(mapper, converter, transaction);

    @ParameterizedTest
    @CsvSource({
            "2026-12-31T15:59:59Z, EVENING",
            "2026-12-31T16:00:00Z, EVENING",
            "2026-12-31T20:59:59Z, EVENING",
            "2026-12-31T21:00:00Z, MORNING",
            "2027-01-01T02:59:59Z, MORNING",
            "2027-01-01T03:00:00Z, NOON",
            "2027-01-01T05:59:59Z, NOON",
            "2027-01-01T06:00:00Z, AFTERNOON",
            "2027-01-01T09:59:59Z, AFTERNOON",
            "2027-01-01T10:00:00Z, EVENING"
    })
    void currentUsesBeijingTimeAtEachBoundary(String instant, String expectedPeriod) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        when(mapper.selectRandomContent(expectedPeriod)).thenReturn("箴言示例");

        assertEquals("箴言示例", service.current(clock));
        verify(mapper).selectRandomContent(expectedPeriod);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void emptyPeriodDoesNotUseAnotherPeriod() {
        Clock noon = Clock.fixed(Instant.parse("2026-12-31T04:00:00Z"), ZoneOffset.UTC);

        assertNull(service.current(noon));
        verify(mapper).selectRandomContent("NOON");
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void regularUserCanReadCurrentButCannotMaintainEvenWithMenuPermissions() {
        var audit = mock(OperateLogWriter.class);
        var operator = mock(CurrentOperatorProvider.class);
        var identity = mock(CurrentUserContext.class);
        doThrow(new BizException(ResultEnum.PERMISSION_ERROR, "禁止")).when(identity).checkAdministrator();
        var proxy = new AspectJProxyFactory(service);
        proxy.addAspect(new AdministratorOnlyAspect(identity));
        proxy.addAspect(new BizLogAspect(JsonMapper.builder().build(), audit, operator, mock(ClientIpResolver.class)));
        MottoService secured = proxy.getProxy();

        assertThrows(BizException.class, () -> secured.listPage(new MottoListForm()));
        assertThrows(BizException.class, () -> secured.detail(1L));
        assertThrows(BizException.class, () -> secured.save(new MottoSaveForm()));
        assertThrows(BizException.class, () -> secured.delete(new MottoDeleteForm()));
        verifyNoInteractions(mapper, converter, transaction, audit, operator);

        when(mapper.selectRandomContent(anyString())).thenReturn("当前时段的正文");
        assertEquals("当前时段的正文", secured.current());
        verifyNoInteractions(converter, transaction, audit, operator);
    }
}
