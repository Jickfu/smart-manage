package sm.domain.sys.openapi.management.service;

import jakarta.validation.Validation;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.openapi.management.controller.OpenApiManagementController;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiGrantMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.domain.sys.openapi.management.model.form.OpenApiCatalogTestForm;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.openapi.OpenApiOperation;
import sm.system.openapi.OpenApiOperationRegistry;
import sm.system.security.authorization.AdministratorOnly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OpenApiCatalogTestServiceTests {
    @Mock
    private OpenApiReleaseMapper releaseMapper;
    @Mock
    private OpenApiApplicationMapper applicationMapper;
    @Mock
    private OpenApiGrantMapper grantMapper;
    @Mock
    private OpenApiOperationRegistry operationRegistry;
    @Mock
    private OpenApiRuntimeAccessService runtimeAccessService;
    @Mock
    private JsonMapper jsonMapper;
    @InjectMocks
    private OpenApiCatalogTestService service;

    @Test
    void serviceRequiresRealAdministratorIdentityAtThePublicBoundary() {
        assertThat(OpenApiCatalogTestService.class).hasAnnotation(AdministratorOnly.class);
    }

    @Test
    void trialExecutionRequiresDedicatedPermissionAndOmitsBusinessPayloadsFromAuditLogs() throws NoSuchMethodException {
        var endpoint = OpenApiManagementController.class.getMethod("catalogTestExecute", OpenApiCatalogTestForm.class);
        assertThat(endpoint.getAnnotation(SaCheckPermission.class).value()).containsExactly("sys:openapi:catalog:test");
        var audit = OpenApiCatalogTestService.class.getMethod("execute", OpenApiCatalogTestForm.class).getAnnotation(BizLog.class);
        assertThat(audit.recordRequest()).isFalse();
        assertThat(audit.recordResponse()).isFalse();
    }

    @Test
    void requestJsonLimitUsesUtf8Bytes() {
        // JSON 结构占 9 字节，21842 个汉字和 1 个 ASCII 字符补足 65536 字节。
        String json = "{\"id\":\"" + "名".repeat(21842) + "a\"}";
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(new OpenApiCatalogTestForm(1L, 2L, 1, json))).isEmpty();
            assertThat(validator.validate(new OpenApiCatalogTestForm(1L, 2L, 1, json + " ")))
                    .singleElement().satisfies(violation -> assertThat(violation.getMessage()).contains("64 KiB"));
        }
    }

    @Test
    void mismatchedRouteBlocksBothCandidateSelectionAndExecutionEvenWithTestHandler() {
        var release = new OpenApiReleaseEntity();
        release.setId(1L);
        release.setOperationKey("test.query");
        release.setApiNumber("test");
        release.setApiVersion("v1");
        release.setHttpMethod("POST");
        release.setPath("/openapi/test");
        release.setStatus("PUBLISHED");
        when(releaseMapper.selectById(1L)).thenReturn(release);
        when(operationRegistry.findByKey("test.query")).thenReturn(
                new OpenApiOperation("test.query", "test", "v1", "测试", "POST", "/openapi/new",
                        "sys", "系统管理", "base", "基础平台", "test", "测试", request -> request));

        assertThatThrownBy(() -> service.availableApplications(1L)).isInstanceOf(BizException.class)
                .hasMessageContaining("请求路径与代码注册不一致");
        assertThatThrownBy(() -> service.execute(new OpenApiCatalogTestForm(1L, 2L, 1, "{}")))
                .isInstanceOf(BizException.class).hasMessageContaining("请求路径与代码注册不一致");
        verifyNoInteractions(runtimeAccessService, jsonMapper, grantMapper, applicationMapper);
    }

    @Test
    void rejectsOperationWithoutExplicitTestHandlerBeforeAnyBusinessExecution() {
        OpenApiReleaseEntity release = new OpenApiReleaseEntity();
        release.setId(1L);
        release.setOperationKey("not.testable");
        release.setStatus("PUBLISHED");
        when(releaseMapper.selectById(1L)).thenReturn(release);
        when(operationRegistry.findByKey("not.testable")).thenReturn(null);

        assertThatThrownBy(() -> service.execute(new OpenApiCatalogTestForm(1L, 2L, 1, "{}")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("未开放管理端业务试调");
        verifyNoInteractions(runtimeAccessService, jsonMapper);
    }
}
