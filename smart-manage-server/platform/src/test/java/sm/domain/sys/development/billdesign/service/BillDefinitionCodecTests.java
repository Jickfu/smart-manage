package sm.domain.sys.development.billdesign.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillDefinitionCodecTests {
    private static final String MODEL = """
    {"objectKey":"demo.office.verify","name":"行程","entities":[
      {"id":"main","key":"head","name":"单头","tableName":"t_demo_verify","fields":[
        {"id":"owner","key":"owner","type":"USER","column":"owner_id","name":"负责人","rules":{"filter":{"attribute":"name","operator":"PREFIX","value":"内部筛选值"}}},
        {"id":"title","key":"title","type":"TEXT","column":"title","name":"标题"}]}],
      "layout":{"id":"root","type":"Flex","children":[{"id":"card","type":"Card","collapsible":true,"children":[
        {"id":"panel","type":"FieldPanel","children":[{"type":"Field","id":"who","fieldId":"owner"},{"type":"Field","id":"what","fieldId":"title"}]}]}]},
      "listFields":["title"],"operations":["save"],
      "listView":{"columns":[{"id":"name","path":"title"}],"quick":["title"],"common":[],"advanced":[],"fixedFilters":[{"path":"title","operator":"EQ","values":["受限范围"]}],"defaultFilters":[]},
      "plugins":[{"id":"order","key":"trimKeyword","enabled":true,"event":"list.beforeQuery","bindings":{}},
      {"id":"service","key":"trimText","enabled":true,"event":"save.beforeWrite","bindings":{"text":"title"}}]}
    """;
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillDefinitionCodec codec = new BillDefinitionCodec(json);
    @Test
    void legacyDocumentAndCurrentPackageHaveTheSameDefinition() {
        var original = codec.read(MODEL);
        var document = codec.write(original);
        assertEquals(2, json.readTree(document).get("schemaVersion").intValue());
        assertEquals(original, codec.read(document));
        assertThrows(BizException.class, () -> codec.read("{\"schemaVersion\":3,\"definition\":{}}"));
    }

    @Test
    void clientProjectionNeverCarriesStorageOrServerOnlyConditions() {
        var model = codec.read(MODEL);
        BillChecks.publish(model);
        var page = BillPageProjection.page(model);
        String wire = json.writeValueAsString(page);
        for (String hidden : List.of("tableName", "t_demo_verify", "owner_id", "\"column\"", "trimText", "受限范围", "内部筛选值")) {
            assertFalse(wire.contains(hidden), hidden);
        }
        assertTrue(wire.contains("trimKeyword"));
        assertEquals(1, model.listView().fixedFilters().size());
        assertTrue(page.listView().fixedFilters().isEmpty());
    }

    @Test
    void controlledFieldsCannotBeTargetsOfChangeHandlers() {
        var plugins = new BillPlugins(List.of(), List.of(), List.of());
        var source = MODEL.replace("\"type\":\"TEXT\"", "\"type\":\"TEXT\",\"rules\":{\"readOnly\":true}")
                .replace("\"key\":\"trimText\"", "\"key\":\"clearValue\",\"triggerId\":\"owner\"")
                .replace("save.beforeWrite", "form.change").replace("\"text\":\"title\"", "\"target\":\"title\"");
        var model = json.readValue(source, BillDefinitionForm.class);
        BillChecks.publish(model);
        assertThrows(BizException.class, () -> plugins.validate(model));
    }
}
