package sm.domain.sys.openapi.management.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import sm.domain.sys.openapi.common.model.form.OpenApiListForm;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenApiManagementQueryTests {

    @Test
    void creatingCredentialsDoesNotPersistTheOneTimeResponseInOperationLogs() throws Exception {
        var method = OpenApiManagementService.class.getMethod("createCredential",
                sm.domain.sys.openapi.management.model.form.OpenApiCredentialCreateForm.class);
        assertFalse(method.getAnnotation(sm.system.aop.log.BizLog.class).recordResponse());
    }

    private final OpenApiApplicationMapper applicationMapper = mock(OpenApiApplicationMapper.class);
    private final OpenApiManagementService service = mock(OpenApiManagementService.class, CALLS_REAL_METHODS);

    @BeforeAll
    static void initializeMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "openapi-application-query"), OpenApiApplicationEntity.class);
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
}
