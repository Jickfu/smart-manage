package sm.domain.sys.openapi.management.service;

import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.validation.Validation;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.basicdata.openapi.BasicDataOpenApiContributor;
import sm.domain.sys.base.basicdata.openapi.service.BasicDataOpenApiService;
import sm.domain.sys.openapi.common.model.form.OpenApiListForm;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.system.openapi.OpenApiOperation;
import sm.system.openapi.OpenApiOperationRegistry;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

/** 迁移发布的系统管理 API 与代码注册必须一一对应，导出时展示相同的版本和注册状态。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiReleaseDocumentationPostgresTests {
    @Test
    void publishedPlatformReleasesMatchRegisteredOperationsAndExportedExamples() throws Exception {
        String url = System.getProperty("smartManage.testDbUrl");
        assertTrue(url != null && url.contains("/smart_manage_verify_"), "只能使用空库验证脚本创建的临时数据库");
        var database = new PostgresWriteFixture(OpenApiReleaseMapper.class);
        var releases = database.session().getMapper(OpenApiReleaseMapper.class)
                .selectList(new LambdaQueryWrapper<OpenApiReleaseEntity>().eq(OpenApiReleaseEntity::getDomainKey, "sys"));
        var mapper = JsonMapper.builder().build();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var registry = new OpenApiOperationRegistry(List.of(new BasicDataOpenApiContributor(
                    mock(BasicDataOpenApiService.class), mapper, factory.getValidator())));
            var exporter = new OpenApiMarkdownDocumentGenerator(mapper, registry);
            assertThat(releases).extracting(OpenApiReleaseEntity::getOperationKey)
                    .containsExactlyInAnyOrderElementsOf(registry.all().stream().map(OpenApiOperation::operationKey).toList());
            for (var release : releases) {
                var registration = OpenApiRegistration.check(registry, release);
                assertThat(registration.matched()).as("%s %s", release.getOperationKey(), registration.reason()).isTrue();
                String markdown = new String(exporter.generate(List.of(release)), StandardCharsets.UTF_8);
                assertThat(markdown).contains("已注册", release.getRequestExample(), release.getResponseExample());
            }
        }
    }

    @Test
    void catalogFiltersPublishedVersionsWithinSearchScope() throws Exception {
        String url = System.getProperty("smartManage.testDbUrl");
        assertTrue(url != null && url.contains("/smart_manage_verify_"), "只能使用空库验证脚本创建的临时数据库");
        var session = new PostgresWriteFixture(OpenApiReleaseMapper.class).session();
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        session.getConfiguration().addInterceptor(interceptor);
        var service = mock(OpenApiManagementService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "releaseMapper", session.getMapper(OpenApiReleaseMapper.class));
        ReflectionTestUtils.setField(service, "operationRegistry", new OpenApiOperationRegistry(List.of()));
        var form = new OpenApiListForm();
        form.setKeyword("sys.basicData.items.queryByCategory");
        form.setFilters("""
                [{"field":"status","operator":"IN","values":["PUBLISHED"]},
                 {"field":"apiVersion","operator":"EQ","value":"v1"},
                 {"field":"path","operator":"CONTAINS","value":"/basic-data/"}]
                """);
        var page = service.catalogList(form);
        assertEquals(1, page.getTotal());
        var release = page.getRecords().getFirst();
        assertFalse(release.containsKey("requestSchema"));
        assertFalse(release.containsKey("responseExample"));
        assertEquals("MISSING", release.get("registrationStatus"));
        assertTrue(service.catalogDetail((Long) release.get("id")).containsKey("requestSchema"));
        form.setFilters("""
                [{"field":"status","operator":"IN","values":["DRAFT","OFFLINE"]}]
                """);
        assertEquals(0, service.catalogList(form).getTotal());
    }
}
