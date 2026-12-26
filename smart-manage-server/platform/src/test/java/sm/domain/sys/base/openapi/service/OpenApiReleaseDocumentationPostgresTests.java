package sm.domain.sys.base.openapi.service;

import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.validation.Validation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.basicdata.openapi.BasicDataOpenApiContributor;
import sm.domain.sys.base.basicdata.openapi.service.BasicDataOpenApiService;
import sm.domain.sys.base.openapi.mapper.OpenApiReleaseMapper;
import sm.domain.sys.base.openapi.model.entity.OpenApiReleaseEntity;
import sm.system.openapi.OpenApiOperation;
import sm.system.openapi.OpenApiOperationRegistry;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
}
