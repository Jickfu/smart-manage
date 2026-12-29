package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.FieldType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void systemFieldsAndDetailSetsCannotOverwriteOtherVariables() {
        for (String existing : List.of("billId", "billNumber", "costs")) {
            var conflicting = json.readValue(MODEL.replace("reason", existing), BillDefinitionForm.class);
            assertThrows(BizException.class, () -> BillWorkflowFields.validate(conflicting));
        }
    }
}
