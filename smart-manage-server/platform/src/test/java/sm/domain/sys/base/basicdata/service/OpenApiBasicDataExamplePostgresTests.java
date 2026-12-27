package sm.domain.sys.base.basicdata.service;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.form.BasicDataCommandForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataItemSaveForm;
import sm.domain.sys.base.basicdata.openapi.BasicDataOpenApiContributor;
import sm.domain.sys.base.basicdata.openapi.service.BasicDataOpenApiService;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/** 从真实保存链路获得路径和叶子标识，避免用手工拼出的响应重复发布示例中的错误。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiBasicDataExamplePostgresTests {
    private static final long CATEGORY_ID = -9300230L;

    @Test
    void publishedExampleMatchesStoredRootAndDescendantsUseOnlyItemPaths() throws Exception {
        String url = System.getProperty("smartManage.testDbUrl");
        assertTrue(url != null && url.contains("/smart_manage_verify_"), "只能使用空库验证脚本创建的临时数据库");
        var database = new PostgresWriteFixture(BasicDataCategoryMapper.class, BasicDataItemMapper.class);
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/basicdata/BasicDataItemMapper.xml");
        var categoryMapper = session.getMapper(BasicDataCategoryMapper.class);
        var itemMapper = session.getMapper(BasicDataItemMapper.class);
        var writer = new BasicDataTxService(categoryMapper, itemMapper, null, null, null, mock(CurrentUserContext.class));
        var service = new BasicDataOpenApiService(categoryMapper, itemMapper);
        var release = database.jdbc.queryForMap("""
                SELECT request_example, response_schema, response_example FROM t_sys_openapi_release
                WHERE operation_key = ?
                """, BasicDataOpenApiContributor.OPERATION_KEY);
        var mapper = JsonMapper.builder().build();
        String category = mapper.readTree(release.get("request_example").toString()).get("categoryNumber").asText();
        JsonNode schema = mapper.readTree(release.get("response_schema").toString());
        JsonNode example = mapper.readTree(release.get("response_example").toString());
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            database.jdbc.update("""
                    INSERT INTO t_sys_basic_data_category(id, number, name, domain_id)
                    SELECT ?, '分类编码', '分类名称', id FROM t_sys_domain ORDER BY id LIMIT 1
                    """, CATEGORY_ID);
            Long root = writer.saveItem(item("资料编码", "资料名称", null));
            JsonNode response = mapper.valueToTree(service.queryByCategory(category));
            assertEquals(Set.copyOf(response.propertyNames()), Set.copyOf(schema.get("properties").propertyNames()));
            assertEquals("string", schema.get("properties").get("categoryName").get("type").asText());
            assertEquals(Set.copyOf(response.get("items").get(0).propertyNames()),
                    Set.copyOf(schema.get("properties").get("items").get("items").get("properties").propertyNames()));
            assertEquals(response, example);

            writer.saveItem(item("子编码", "子名称", root));
            assertEquals(List.of(new BasicDataOpenApiService.BasicDataItem(
                    "子编码", "子名称", "资料编码", "资料编码/子编码", "资料名称/子名称")),
                    service.queryByCategory(category).items());
            writer.updateItemEnabled(List.of(new BasicDataCommandForm(root, itemMapper.selectById(root).getVersion())), false);
            assertTrue(service.queryByCategory(category).items().isEmpty());
        });
    }

    private BasicDataItemSaveForm item(String number, String name, Long parentId) {
        var form = new BasicDataItemSaveForm();
        form.setCategoryId(CATEGORY_ID);
        form.setNumber(number);
        form.setName(name);
        form.setParentId(parentId);
        return form;
    }
}
