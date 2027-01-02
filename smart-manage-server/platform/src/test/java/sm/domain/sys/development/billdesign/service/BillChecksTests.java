package sm.domain.sys.development.billdesign.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillChecksTests {
    private static final String MODEL = """
    {"objectKey":"demo.office.sample","name":"示例","entities":[
     {"id":"main","key":"head","name":"单头","tableName":"t_demo_sample","fields":[
        {"id":"text","name":"备注","key":"remark","column":"remark","type":"TEXT"}]},
     {"id":"rows","key":"costs","name":"费用","tableName":"t_demo_sample_cost","fields":[
        {"id":"amount","name":"金额","key":"amount","column":"amount","type":"DECIMAL"}]}],
     "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
        {"id":"input","type":"Field","fieldId":"text"}]},
        {"id":"table","type":"EntryTable","entityId":"rows","children":[{"id":"cell","type":"Field","fieldId":"amount"}]}]},
     "operations":["save"],"listFields":["text"],"plugins":[]}
    """;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void acceptsUpToFourPanelColumnsAndRejectsInvalidSpans() {
        String panel = MODEL.replace("\"type\":\"FieldPanel\"", "\"type\":\"FieldPanel\",\"maxColumns\":3");
        assertDoesNotThrow(() -> BillChecks.publish(json.readValue(panel, BillDefinitionForm.class)));
        for (String value : new String[]{"\"maxColumns\":0", "\"maxColumns\":5", "\"columnSpan\":1", "\"columnSpan\":4"}) {
            var invalid = json.readValue(panel.replace("\"maxColumns\":3", value), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> BillChecks.draft(invalid));
        }
    }

    @Test
    void unfinishedLayoutCanBeSavedButNotPublished() {
        assertDoesNotThrow(() -> BillChecks.publish(json.readValue(MODEL, BillDefinitionForm.class)));
        var incomplete = json.readValue(MODEL.replace("{\"id\":\"input\",\"type\":\"Field\",\"fieldId\":\"text\"}", ""), BillDefinitionForm.class);
        assertDoesNotThrow(() -> BillChecks.draft(incomplete));
        assertThrows(BizException.class, () -> BillChecks.publish(incomplete));
    }

    @Test
    void rejectsProtectionOfComputedOrReadOnlyFields() {
        var model = MODEL.replace("\"plugins\":[]", "\"plugins\":[],\"sourceLockedFields\":[\"text\"]");
        assertDoesNotThrow(() -> BillChecks.publish(json.readValue(model, BillDefinitionForm.class)));
        for (String rule : new String[]{"\"sumFieldId\":\"amount\"", "\"readOnly\":true", "\"hidden\":true"}) {
            var invalid = model.replace("\"type\":\"TEXT\"", "\"type\":\"DECIMAL\",\"rules\":{" + rule + "}");
            assertThrows(BizException.class, () -> BillChecks.draft(json.readValue(invalid, BillDefinitionForm.class)));
        }
    }

    @Test
    void everySavedDraftMustStillOpenInDesigner() {
        reject("\"input\"", "\"text\"");
        reject("\"input\"", "\"toString\"");
        reject("\"fieldId\":\"text\"", "\"fieldId\":\"amount\"");
        reject("\"key\":\"remark\"", "\"key\":\"constructor\"");
        reject("\"plugins\":[]", "\"plugins\":[null]");
        reject("\"plugins\":[]", "\"plugins\":[{\"id\":\"binding\",\"key\":\"trimText\",\"enabled\":true,\"event\":\"save.beforeWrite\",\"bindings\":{\"text\":\"missing\"}}]");
        reject("\"children\":[{\"id\":\"panel\"", "\"children\":[{\"id\":\"duplicate\",\"type\":\"EntryTable\",\"entityId\":\"rows\",\"children\":[]},{\"id\":\"panel\"");
    }

    private void reject(String oldValue, String replacement) {
        var invalid = json.readValue(MODEL.replace(oldValue, replacement), BillDefinitionForm.class);
        assertThrows(BizException.class, () -> BillChecks.draft(invalid));
    }
}
