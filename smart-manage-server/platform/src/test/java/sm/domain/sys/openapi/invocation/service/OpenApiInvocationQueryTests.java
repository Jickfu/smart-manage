package sm.domain.sys.openapi.invocation.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import sm.domain.sys.openapi.common.model.form.OpenApiListForm;
import sm.domain.sys.openapi.invocation.mapper.OpenApiInvocationLogMapper;
import sm.domain.sys.openapi.invocation.model.entity.OpenApiInvocationLogEntity;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpenApiInvocationQueryTests {
    private final OpenApiInvocationLogMapper invocationMapper = mock(OpenApiInvocationLogMapper.class);
    private final OpenApiInvocationService service = new OpenApiInvocationService(invocationMapper);

    @BeforeAll
    static void initializeMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "openapi-invocation-query"), OpenApiInvocationLogEntity.class);
    }

    @Test
    void monitoringFiltersAndSortReachDatabaseWithoutFetchingPayloads() {
        OpenApiListForm form = new OpenApiListForm();
        form.setKeyword("调用_10%");
        form.setFilters("""
                [{"field":"requestTime","operator":"BETWEEN","values":["2026-12-01","2026-12-02"]},
                 {"field":"resultType","operator":"IN","values":["BUSINESS_FAILED","SYSTEM_FAILED"]},
                 {"field":"durationMs","operator":"GE","value":100},
                 {"field":"requestId","operator":"EQ","value":"request-123"}]
                """);
        form.setSortField("durationMs");
        form.setSortOrder("DESC");
        when(invocationMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<OpenApiInvocationLogEntity> wrapper = invocation.getArgument(1);
            String sql = wrapper.getSqlSegment();
            assertTrue(sql.contains("request_time >="));
            assertTrue(sql.contains("request_time <"));
            assertTrue(sql.contains("result_type IN"));
            assertTrue(sql.contains("duration_ms >="));
            assertTrue(sql.contains("request_id ="));
            assertTrue(wrapper.getParamNameValuePairs().containsValue("调用_10%"));
            assertTrue(sql.contains("ORDER BY duration_ms DESC,id DESC"));
            assertFalse(wrapper.getSqlSelect().contains("request_body"));
            assertFalse(wrapper.getSqlSelect().contains("response_body"));
            return invocation.<Page<OpenApiInvocationLogEntity>>getArgument(0);
        });

        service.invocationList(form);
    }

    @Test
    void unregisteredMonitoringFieldIsRejectedBeforeDatabaseQuery() {
        OpenApiListForm form = new OpenApiListForm();
        form.setFilters("[{\"field\":\"requestBody\",\"operator\":\"CONTAINS\",\"value\":\"secret\"}]");

        assertThrows(BizException.class, () -> service.invocationList(form));
        verifyNoInteractions(invocationMapper);
    }

    @Test
    void detailUsesTimeRangeSoDisplayedSecondCanLocateMicrosecondRecord() {
        LocalDateTime requestTime = LocalDateTime.of(2026, 12, 2, 9, 0, 1);
        OpenApiInvocationLogEntity entity = new OpenApiInvocationLogEntity();
        entity.setId(20L);
        entity.setRequestTime(requestTime.plusNanos(123_000_000));
        when(invocationMapper.selectOne(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<OpenApiInvocationLogEntity> wrapper = invocation.getArgument(0);
            String sql = wrapper.getSqlSegment();
            assertTrue(sql.contains("id ="));
            assertTrue(sql.contains("request_time >="));
            assertTrue(sql.contains("request_time <"));
            assertTrue(wrapper.getParamNameValuePairs().containsValue(requestTime));
            assertTrue(wrapper.getParamNameValuePairs().containsValue(requestTime.plusSeconds(1)));
            return entity;
        });

        assertEquals(20L, service.invocationDetail(20L, requestTime).get("id"));
    }

    @Test
    void operationStatsAreLoadedOnlyOnDemand() {
        var clock = Clock.fixed(Instant.parse("2026-12-31T16:00:00.123456789Z"), ZoneOffset.UTC);
        assertFalse(service.invocationStats(false).containsKey("operations"));
        verify(invocationMapper, never()).selectLast24HoursByOperation(any(), any());
        assertTrue(service.invocationStats(true, clock).containsKey("operations"));
        var end = LocalDateTime.of(2027, 1, 1, 0, 0, 0, 123_456_000);
        verify(invocationMapper).selectLast24HoursSummary(end.minusHours(24), end);
        verify(invocationMapper).selectLast24HoursByOperation(end.minusHours(24), end);
    }

    @Test
    void missingDetailIsReportedExplicitly() {
        assertThrows(BizException.class, () -> service.invocationDetail(null, LocalDateTime.now()));
        verifyNoInteractions(invocationMapper);
        assertThrows(BizException.class, () -> service.invocationDetail(20L, LocalDateTime.now()));
    }
}
