package sm.domain.sys.base.openapi.service;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import sm.domain.sys.base.openapi.mapper.OpenApiApplicationMapper;
import sm.domain.sys.base.openapi.mapper.OpenApiInvocationLogMapper;
import sm.domain.sys.base.openapi.model.entity.OpenApiApplicationEntity;
import sm.domain.sys.base.openapi.model.entity.OpenApiInvocationLogEntity;
import sm.domain.sys.base.openapi.model.form.OpenApiListForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpenApiManagementQueryTests {

    @Test
    void creatingCredentialsDoesNotPersistTheOneTimeResponseInOperationLogs() throws Exception {
        var method = OpenApiManagementService.class.getMethod("createCredential",
                sm.domain.sys.base.openapi.model.form.OpenApiCredentialCreateForm.class);
        org.junit.jupiter.api.Assertions.assertFalse(method.getAnnotation(sm.system.aop.log.BizLog.class).recordResponse());
    }

    private final OpenApiApplicationMapper applicationMapper = mock(OpenApiApplicationMapper.class);
    private final OpenApiInvocationLogMapper invocationMapper = mock(OpenApiInvocationLogMapper.class);
    private final OpenApiManagementService service = mock(OpenApiManagementService.class, CALLS_REAL_METHODS);

    @BeforeAll
    static void initializeMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "openapi-application-query"), OpenApiApplicationEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "openapi-invocation-query"), OpenApiInvocationLogEntity.class);
    }

    @Test
    void applicationColumnFiltersReachDatabaseAndPreserveDisabledSelection() {
        ReflectionTestUtils.setField(service, "applicationMapper", applicationMapper);
        OpenApiListForm form = new OpenApiListForm();
        form.setKeyword("合作方_10%");
        form.setFilters("""
                [{"field":"number","operator":"CONTAINS","value":"partner"},
                 {"field":"name","operator":"STARTS_WITH","value":"系统"},
                 {"field":"enabled","operator":"IN","values":[false]}]
                """);
        when(applicationMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<OpenApiApplicationEntity> wrapper = invocation.getArgument(1);
            String sql = wrapper.getSqlSegment();
            assertTrue(sql.contains("number LIKE"));
            assertTrue(sql.contains("name LIKE"));
            assertTrue(sql.contains("enabled IN"));
            assertTrue(wrapper.getParamNameValuePairs().containsValue("%合作方\\_10\\%%"));
            assertTrue(wrapper.getParamNameValuePairs().containsValue(Boolean.FALSE));
            return invocation.<Page<OpenApiApplicationEntity>>getArgument(0);
        });

        service.applicationList(form);
    }

    @Test
    void monitoringFiltersAndSortReachDatabaseWithoutFetchingPayloads() {
        ReflectionTestUtils.setField(service, "invocationLogMapper", invocationMapper);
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
        ReflectionTestUtils.setField(service, "invocationLogMapper", invocationMapper);
        OpenApiListForm form = new OpenApiListForm();
        form.setFilters("[{\"field\":\"requestBody\",\"operator\":\"CONTAINS\",\"value\":\"secret\"}]");

        assertThrows(BizException.class, () -> service.invocationList(form));
        verifyNoInteractions(invocationMapper);
    }

    @Test
    void detailUsesTimeRangeSoDisplayedSecondCanLocateMicrosecondRecord() {
        ReflectionTestUtils.setField(service, "invocationLogMapper", invocationMapper);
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
        ReflectionTestUtils.setField(service, "invocationLogMapper", invocationMapper);
        assertFalse(service.invocationStats(false).containsKey("operations"));
        verify(invocationMapper, never()).selectLast24HoursByOperation();
        assertTrue(service.invocationStats(true).containsKey("operations"));
        verify(invocationMapper).selectLast24HoursByOperation();
    }

    @Test
    void missingDetailIsReportedExplicitly() {
        ReflectionTestUtils.setField(service, "invocationLogMapper", invocationMapper);

        assertThrows(BizException.class, () -> service.invocationDetail(null, LocalDateTime.now()));
        verifyNoInteractions(invocationMapper);
        assertThrows(BizException.class, () -> service.invocationDetail(20L, LocalDateTime.now()));
    }
}
