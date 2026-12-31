package sm.domain.sys.development.billdesign.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillFormPlugin;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin.Parameter;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillPluginsTests {
    private static final String MODEL = """
            {"objectKey":"demo.office.sample","name":"示例","entities":[
             {"id":"main","key":"head","name":"单头","tableName":"t_demo_sample","fields":[
                {"id":"text","name":"备注","key":"remark","column":"remark","type":"TEXT"}]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                {"id":"input","type":"Field","fieldId":"text"}]}]},
             "operations":["save"],"listFields":["text"],"plugins":[
             {"id":"event","key":"office.hint.v1","event":"form.change","enabled":true,"bindings":{"note":"text"}}]}
            """;

    @Test
    void formPluginsCanReadCalculatedFieldsButCannotWriteThem() {
        var plugins = new BillPlugins(List.of(), List.of(), List.of());
        var json = JsonMapper.builder().build();
        String body = """
                {"objectKey":"demo.office.sample","name":"示例","entities":[
                 {"id":"main","key":"head","name":"单头","tableName":"t_demo_sample","fields":[
                  {"id":"reason","name":"事由","key":"reason","column":"reason","type":"TEXT"},
                  {"id":"text","name":"备注","key":"remark","column":"remark","type":"TEXT"}]}],
                 "rules":[{"id":"calc","name":"生成备注","enabled":%s,"targetId":"%s","action":"ASSIGN","match":"ALL",
                  "conditions":[],"whenTrue":{"kind":"LITERAL","literal":"示例"}}],
                 "plugins":[{"id":"copy","key":"copyValue","event":"form.change","enabled":true,"bindings":{"source":"reason","target":"text"}}]}
                """;
        var conflict = json.readValue(body.formatted(true, "text"), BillDefinitionForm.class);
        assertThrows(BizException.class, () -> plugins.validate(conflict));
        assertDoesNotThrow(() -> plugins.validate(json.readValue(body.formatted(false, "text"), BillDefinitionForm.class)));
        assertDoesNotThrow(() -> plugins.validate(json.readValue(body.formatted(true, "reason"), BillDefinitionForm.class)));
    }

    @Test
    void formHandlersMustBeRegisteredAndMatchTheFieldType() {
        var form = new BillFormPlugin("office.hint.v1", "提示", List.of(new Parameter("note", "提示字段", List.of("TEXT"))));
        var plugins = new BillPlugins(List.of(), List.of(form), List.of());
        var json = JsonMapper.builder().build();
        var definition = json.readValue(MODEL, BillDefinitionForm.class);
        assertEquals(List.of("form.change"), plugins.catalog().getLast().events());
        assertDoesNotThrow(() -> plugins.validate(definition));
        assertThrows(BizException.class, () -> new BillPlugins(List.of(), List.of(), List.of()).validate(definition));
        assertThrows(BizException.class, () -> plugins.validate(json.readValue(MODEL.replace("TEXT", "INTEGER"), BillDefinitionForm.class)));
        assertThrows(BizException.class, () -> plugins.validate(json.readValue(MODEL.replace("form.change", "save.validate"), BillDefinitionForm.class)));
        assertThrows(IllegalArgumentException.class, () -> new BillPlugins(List.of(), List.of(form, form), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new BillPlugins(List.of(), List.of(new BillFormPlugin("copyEmpty", "重名", form.parameters())), List.of()));
    }
}
