package sm.domain.sys.openapi.management.service;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.system.openapi.OpenApiOperation;
import sm.system.openapi.OpenApiOperationRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class OpenApiMarkdownDocumentGeneratorTests {
    @Test
    void generatesCommonMarkDocumentFromReleaseMetadata() {
        OpenApiReleaseEntity release = new OpenApiReleaseEntity();
        release.setName("查询 *基础资料*");
        release.setApiVersion("v1");
        release.setApiNumber("sys.basic-data.items");
        release.setOperationKey("sys.basicData.items.queryByCategory");
        release.setHttpMethod("POST");
        release.setPath("/openapi/items/query");
        release.setDomainName("系统管理");
        release.setApplicationName("基础平台");
        release.setFeatureName("基础资料");
        release.setStatus("PUBLISHED");
        release.setDescription("接口说明");
        release.setDocumentation("协议说明");
        release.setRequestExample("{\"categoryNumber\":\"demo\"}");
        release.setResponseExample("{\"items\":[{\"number\":\"A001\",\"parentNumber\":null,\"name\":\"\"}]}");
        release.setRequestSchema("{\"type\":\"object\",\"required\":[\"categoryNumber\"],"
                + "\"properties\":{\"categoryNumber\":{\"type\":\"string\"}}}");
        release.setResponseSchema("{\"type\":\"object\",\"properties\":{\"items\":{\"type\":\"array\","
                + "\"items\":{\"type\":\"object\",\"properties\":{\"number\":{\"type\":\"string\"},"
                + "\"name\":{\"type\":\"string\"},\"note\":{\"type\":\"string\"},"
                + "\"parentNumber\":{\"type\":[\"string\",\"null\"]}}}}}}");

        String markdown = new String(new OpenApiMarkdownDocumentGenerator(
                JsonMapper.builder().build(), mock(OpenApiOperationRegistry.class))
                .generate(List.of(release)), StandardCharsets.UTF_8);

        assertThat(markdown).contains("# API 接口文档", "## 查询 \\*基础资料\\*",
                "## 调用方接入指南", "### 请求头与签名", "### Java 完整调用示例",
                "X-Sm-Request-Id", "SM_OPENAPI_SIGNING_KEY", "public class OpenApiClient", "## 业务接口目录",
                "|字段|内容|字段|内容|", "API 编码", "请求 URL", "用途说明", "未注册（未找到对应的代码注册）",
                "|name|string|—|2|\"\"|", "|note|string|—|2|—|", "|parentNumber|string \\| null|—|2|null|",
                "### 请求体参数", "|参数名称|参数类型|必填|说明|层级|示例|", "categoryNumber", "|是|",
                "### 返回参数", "array\\<object\\>", "string \\| null", "A001",
                "### 请求结构示例", "### 返回结构示例", "```json");
        assertThat(markdown).doesNotContain("协议说明", "JSON Schema 无法解析");
    }

    @Test
    void registrationShowsEveryDifferenceAndCannotExposeMismatchedOperation() {
        var operation = new OpenApiOperation("test.items", "test", "v1", "查询资料", "POST", "/openapi/test",
                "sys", "系统管理", "base", "基础平台", "test", "测试");
        var registry = new OpenApiOperationRegistry(List.of(() -> List.of(operation)));
        var release = new OpenApiReleaseEntity();
        release.setName("查询资料");
        release.setOperationKey("test.items");
        release.setApiNumber("test-new");
        release.setApiVersion("v2");
        release.setHttpMethod("GET");
        release.setPath("/openapi/new");
        release.setRequestSchema("{}");
        release.setResponseSchema("{}");
        var registration = OpenApiRegistration.check(registry, release);
        assertThat(registration.status()).isEqualTo("MISMATCH");
        assertThat(registration.operation()).isNull();
        assertThat(registration.reason()).isEqualTo("API 编码、API 版本、请求方式、请求路径与代码注册不一致");
        var generator = new OpenApiMarkdownDocumentGenerator(JsonMapper.builder().build(), registry);
        assertThat(new String(generator.generate(List.of(release)), StandardCharsets.UTF_8))
                .contains("配置不一致（" + registration.reason() + "）");
        release.setOperationKey("another.operation");
        assertThat(OpenApiRegistration.check(registry, release).status()).isEqualTo("MISSING");
        assertThat(OpenApiRegistration.compare(operation, release).reason()).contains("操作标识");
    }

    @Test
    void rejectsInvalidSchemaInsteadOfExportingMisleadingPlaceholderRow() {
        OpenApiReleaseEntity release = new OpenApiReleaseEntity();
        release.setName("异常接口");
        release.setRequestSchema("{");

        OpenApiMarkdownDocumentGenerator generator = new OpenApiMarkdownDocumentGenerator(
                JsonMapper.builder().build(), mock(OpenApiOperationRegistry.class));

        assertThatThrownBy(() -> generator.generate(List.of(release)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("OpenAPI JSON Schema 无法解析");
    }
}
