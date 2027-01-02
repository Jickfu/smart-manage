package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.FieldOption;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.InputKind;
import sm.system.workflow.WorkflowSubmission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillWorkflowFieldsTests {
    private static final String MODEL = """
            {"objectKey":"sys.base.test","name":"出差申请","workflowEnabled":true,
             "entities":[{"key":"head","fields":[
               {"key":"reason","type":"TEXT","name":"事由"},
               {"key":"confirmed","type":"BOOLEAN","name":"已确认"},
               {"key":"tags","type":"MULTI_ENUM","name":"分类"}]},
               {"key":"costs","name":"费用","fields":[
                {"key":"amount","type":"DECIMAL","name":"金额"},
                {"key":"items","type":"MULTI_REFERENCE","name":"关联资料"}]}]}
            """;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void submissionFingerprintPreservesExistingRequestsAndDistinguishesMasterDataInputs() {
        String original = """
                {"objectKey":"sys.base.test","publishedVersion":1,"expectedOrgId":2,"id":null,"version":null,
                 "bizDate":"2030-01-02","values":{"reason":"交流"},"entries":{},
                 "requestId":"dd8429d1-fdd2-4f00-8901-789639e24252"}
                """;
        // 升级前的九字段 BillSaveForm 对该请求的实际指纹。record 按声明顺序写出，Map 则会重排键。
        String expected = "353c9440b03d42d809ed9f31c72d6814cba6935b314e4824dd095a306f5657d5";
        assertEquals(expected, WorkflowSubmission.fingerprint(json.readValue(original, BillSaveForm.class)));
        for (String extra : List.of("\"number\":\"A\"", "\"parentId\":12")) {
            var changed = json.readValue(original.replace("\"id\":null", "\"id\":null," + extra), BillSaveForm.class);
            assertNotEquals(expected, WorkflowSubmission.fingerprint(changed));
        }
    }

    @Test
    void scalarAndDetailVariablesFollowTheSamePublishedFieldsAsTheWorkflowEditor() {
        var definition = json.readValue(MODEL, BillDefinitionForm.class);
        var fields = BillWorkflowFields.from(definition);
        var row = new BillRecordVO.Row(2L, Map.of("amount", "1234567890123456.78", "items", List.of("3", "5")));
        var record = new BillRecordVO(9007199254740993L, 1, "TRIP", LocalDate.of(2030, 1, 2), "B",
                Map.of("confirmed", false, "reason", "交流", "tags", List.of("T")), Map.of("costs", List.of(row)));
        var inputs = fields.variables(record);
        assertEquals("9007199254740993", inputs.get("billId"));
        assertEquals("2030-01-02", inputs.get("bizDate"));
        assertEquals("false", inputs.get("confirmed"));
        assertEquals("交流", inputs.get("reason"));
        assertEquals("事由", fields.labels().get("reason"));
        assertFalse(fields.head().containsKey("tags"));
        assertFalse(inputs.containsKey("tags"));
        assertEquals(Map.of("amount", FieldType.NUMBER), fields.details().get("costs"));
        assertEquals("金额", fields.detailLabels().get("costs.amount"));
        assertEquals(List.of(Map.of("amount", "1234567890123456.78")), inputs.get("costs"));
    }

    @Test
    void providesChoicesByBusinessPathWithoutExposingReferencedRecords() {
        var definition = json.readValue("""
                {"objectKey":"demo.repair.request","name":"设备报修单","workflowEnabled":true,
                 "entities":[{"key":"head","fields":[
                     {"key":"priority","name":"紧急程度","type":"ENUM","options":[
                         {"value":"URGENT","label":"紧急"},{"value":"LEGACY","label":"历史","disabled":true}]},
                     {"key":"equipment","name":"设备","type":"REFERENCE","target":"BILL"},
                     {"key":"tags","name":"标签","type":"MULTI_ENUM"}]},
                    {"key":"costs","name":"费用","fields":[
                     {"key":"priority","name":"分类","type":"ENUM","options":[{"value":"A","label":"交通"}]},
                     {"key":"confirmed","name":"已确认","type":"BOOLEAN"},
                     {"key":"incurred","name":"发生日期","type":"DATE"}]}]}
                """, BillDefinitionForm.class);
        var fields = BillWorkflowFields.from(definition);
        assertEquals(FieldType.TEXT, fields.head().get("priority"));
        assertEquals(List.of(new FieldOption("URGENT", "紧急", false), new FieldOption("LEGACY", "历史", true)), fields.hints().get("priority").options());
        assertEquals(List.of(new FieldOption("A", "交通", false)), fields.hints().get("costs.priority").options());
        assertEquals(List.of("true", "false"), fields.hints().get("costs.confirmed").options().stream().map(FieldOption::value).toList());
        assertEquals(InputKind.DATE, fields.hints().get("bizDate").kind());
        assertEquals(InputKind.REFERENCE, fields.hints().get("billId").kind());
        assertEquals(InputKind.DATE, fields.hints().get("costs.incurred").kind());
        assertEquals(InputKind.REFERENCE, fields.hints().get("equipment").kind());
        assertEquals(List.of(), fields.hints().get("equipment").options());
        assertFalse(fields.hints().containsKey("tags"));
    }

    @Test
    void systemFieldsAndDetailSetsCannotOverwriteOtherVariables() {
        for (String existing : List.of("billId", "billNumber", "costs")) {
            var conflicting = json.readValue(MODEL.replace("reason", existing), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> BillWorkflowFields.validate(conflicting));
        }
    }
}
