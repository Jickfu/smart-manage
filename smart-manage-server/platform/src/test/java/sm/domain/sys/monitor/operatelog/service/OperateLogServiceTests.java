package sm.domain.sys.monitor.operatelog.service;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import sm.domain.sys.monitor.operatelog.converter.OperateLogConverterImpl;
import sm.domain.sys.monitor.operatelog.mapper.OperateLogMapper;
import sm.domain.sys.monitor.operatelog.model.entity.OperateLogEntity;
import sm.domain.sys.monitor.operatelog.model.form.OperateLogListForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OperateLogServiceTests {
    private final OperateLogMapper mapper = mock(OperateLogMapper.class);
    private final OperateLogService service = new OperateLogService(mapper, new OperateLogConverterImpl());

    @Test
    void invalidTimeRangeIsRejectedBeforeQuerying() {
        OperateLogListForm form = new OperateLogListForm();
        form.setBeginTime(LocalDateTime.of(2026, 7, 30, 12, 0));
        form.setEndTime(LocalDateTime.of(2026, 7, 30, 11, 0));

        assertThrows(BizException.class, () -> service.listPage(form));
    }

    @Test
    void currentAccountQueryRequiresAuthenticatedUser() {
        assertThrows(BizException.class,
                () -> service.listCurrentPage(new OperateLogListForm(), null));
    }

    @Test
    void detailContainsTraceAndSanitizedPayloadContract() {
        OperateLogEntity entity = new OperateLogEntity();
        entity.setId(20L);
        entity.setBizName("保存用户");
        entity.setRequestParams("{\"password\":\"***\"}");
        entity.setTraceId("trace-operate");
        when(mapper.selectOne(any())).thenReturn(entity);

        var detail = service.detail(20L, LocalDateTime.of(2026, 12, 31, 23, 59, 59));

        assertEquals("保存用户", detail.getBizName());
        assertEquals("{\"password\":\"***\"}", detail.getRequestParams());
        assertEquals("trace-operate", detail.getTraceId());
    }

    @Test
    void listAndPersonalSummaryOmitCommandDetails() {
        var entity = new OperateLogEntity();
        entity.setBizName("保存用户");
        entity.setErrorMsg("detail");
        entity.setClassName("class");
        entity.setMethodName("method");
        var converter = new OperateLogConverterImpl();
        var json = tools.jackson.databind.json.JsonMapper.builder().build().valueToTree(converter.toListVO(entity));
        assertEquals("保存用户", json.path("bizName").asString());
        for (String name : java.util.List.of("errorMsg", "className", "methodName", "requestParams", "responseBody", "userAgent")) {
            org.junit.jupiter.api.Assertions.assertFalse(json.has(name));
        }
        assertEquals("detail", converter.toDetailVO(entity).getErrorMsg());
    }

    @Test
    void missingDetailIsReportedExplicitly() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThrows(BizException.class, () -> service.detail(20L, LocalDateTime.of(2026, 12, 31, 23, 59, 59)));
    }
}
