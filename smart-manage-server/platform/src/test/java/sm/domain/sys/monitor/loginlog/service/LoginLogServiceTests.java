package sm.domain.sys.monitor.loginlog.service;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import sm.domain.sys.monitor.loginlog.converter.LoginLogConverterImpl;
import sm.domain.sys.monitor.loginlog.mapper.LoginLogMapper;
import sm.domain.sys.monitor.loginlog.model.entity.LoginLogEntity;
import sm.domain.sys.monitor.loginlog.model.form.LoginLogListForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginLogServiceTests {
    private final LoginLogMapper mapper = mock(LoginLogMapper.class);
    private final LoginLogService service = new LoginLogService(mapper, new LoginLogConverterImpl());

    @Test
    void invalidTimeRangeIsRejectedBeforeQuerying() {
        LoginLogListForm form = new LoginLogListForm();
        form.setBeginTime(LocalDateTime.of(2026, 7, 30, 12, 0));
        form.setEndTime(LocalDateTime.of(2026, 7, 30, 11, 0));

        assertThrows(BizException.class, () -> service.listPage(form));
    }

    @Test
    void currentAccountQueryRequiresAuthenticatedUser() {
        LoginLogListForm form = new LoginLogListForm();

        assertThrows(BizException.class, () -> service.listCurrentPage(form, null));
    }

    @Test
    void detailContainsDiagnosticFieldsWithoutTokenData() {
        LoginLogEntity entity = new LoginLogEntity();
        entity.setId(10L);
        entity.setUsername("administrator");
        entity.setUserAgent("test-agent");
        entity.setTraceId("trace-login");
        when(mapper.selectOne(any())).thenReturn(entity);

        var detail = service.detail(10L, LocalDateTime.of(2026, 12, 31, 23, 59, 59));

        assertEquals("administrator", detail.getUsername());
        assertEquals("test-agent", detail.getUserAgent());
        assertEquals("trace-login", detail.getTraceId());
    }

    @Test
    void listAndPersonalSummaryOmitAuthenticationDetails() {
        var entity = new LoginLogEntity();
        entity.setUsername("user");
        entity.setFailReason("detail");
        entity.setGrantId("grant");
        entity.setIssuerUserId(1L);
        entity.setUserId(2L);
        var converter = new LoginLogConverterImpl();
        var json = tools.jackson.databind.json.JsonMapper.builder().build().valueToTree(converter.toListVO(entity));
        assertEquals("user", json.path("username").asString());
        for (String name : java.util.List.of("failReason", "grantId", "issuerUserId", "userId", "userAgent")) {
            org.junit.jupiter.api.Assertions.assertFalse(json.has(name));
        }
        assertEquals("detail", converter.toDetailVO(entity).getFailReason());
    }

    @Test
    void missingDetailIsReportedExplicitly() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThrows(BizException.class, () -> service.detail(10L, LocalDateTime.of(2026, 12, 31, 23, 59, 59)));
    }
}
