package sm.domain.sys.base.openapi.service;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.basicdata.openapi.service.BasicDataOpenApiService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 校验真实迁移发布的参数表及示例，与实际业务返回类型保持一致。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiReleaseDocumentationPostgresTests {
    @Test
    void publishedBasicDataResponseDocumentsEveryActualProperty() {
        String url = System.getProperty("smartManage.testDbUrl");
        assertTrue(url != null && url.contains("/smart_manage_verify_"), "只能使用空库验证脚本创建的临时数据库");
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(url,
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword")));
        var release = jdbc.queryForMap("""
                SELECT response_schema, response_example FROM t_sys_openapi_release
                WHERE operation_key = 'sys.basicData.items.queryByCategory'
                """);
        var mapper = JsonMapper.builder().build();
        JsonNode schema = mapper.readTree(release.get("response_schema").toString());
        JsonNode example = mapper.readTree(release.get("response_example").toString());
        JsonNode response = mapper.valueToTree(new BasicDataOpenApiService.BasicDataResponse(
                "分类编码", "分类名称", List.of(new BasicDataOpenApiService.BasicDataItem(
                        "资料编码", "资料名称", null, "分类编码/资料编码", "分类名称/资料名称"))));

        assertEquals(Set.copyOf(response.propertyNames()), Set.copyOf(schema.get("properties").propertyNames()));
        assertEquals(Set.copyOf(response.propertyNames()), Set.copyOf(example.propertyNames()));
        assertEquals("string", schema.get("properties").get("categoryName").get("type").asText());
        assertEquals("分类名称", example.get("categoryName").asText());
        assertEquals(Set.copyOf(response.get("items").get(0).propertyNames()),
                Set.copyOf(schema.get("properties").get("items").get("items").get("properties").propertyNames()));
        assertEquals(response, example);
    }
}
