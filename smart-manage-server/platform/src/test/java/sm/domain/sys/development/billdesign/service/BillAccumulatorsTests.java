package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillAccumulatorsTests {
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillDefinitionForm model = json.readValue("""
            {"objectKey":"verify.office.claim","name":"申请","operations":["save"],"entities":[
              {"id":"headId","key":"head","fields":[
                {"id":"amount","key":"amount","name":"已使用","type":"DECIMAL","precision":5,"scale":2,"rules":{"readOnly":true,"defaultValue":"0.00","min":"0"}},
                {"id":"times","key":"times","name":"次数","type":"INTEGER","rules":{"readOnly":true}},
                {"id":"positive","key":"positive","name":"仅正值","type":"INTEGER","rules":{"readOnly":true,"min":"1"}},
                {"id":"negative","key":"negative","name":"仅负值","type":"DECIMAL","rules":{"readOnly":true,"max":"-0.01"}},
                {"id":"editable","key":"editable","name":"可填","type":"INTEGER"},
                {"id":"hidden","key":"hidden","name":"隐藏","type":"INTEGER","rules":{"readOnly":true,"hidden":true}},
                {"id":"text","key":"text","name":"说明","type":"TEXT","rules":{"readOnly":true}},
                {"id":"sum","key":"sum","name":"合计","type":"INTEGER","rules":{"readOnly":true,"sumFieldId":"lineAmount"}},
                {"id":"preset","key":"preset","name":"额度","type":"INTEGER","rules":{"readOnly":true,"defaultValue":"1"}},
                {"id":"copy","key":"copy","name":"带入","type":"INTEGER","rules":{"readOnly":true,"defaultSource":"FIELD","defaultFieldId":"preset"}},
                {"id":"limit","key":"limit","name":"上限","type":"INTEGER","rules":{"readOnly":true}},
                {"id":"bounded","key":"bounded","name":"受限","type":"INTEGER","rules":{"readOnly":true,"maxFieldId":"limit"}},
                {"id":"bound","key":"bound","name":"插件参数","type":"INTEGER","rules":{"readOnly":true}}]},
              {"id":"items","key":"items","fields":[{"id":"lineAmount","key":"lineAmount","name":"明细","type":"INTEGER","rules":{"readOnly":true}}]}],
             "plugins":[{"id":"binding","key":"adjust","event":"save.beforeWrite","enabled":true,"bindings":{"result":"bound"}}]}
            """, BillDefinitionForm.class);

    @Test
    void descriptorOnlyOffersIndependentReadOnlyHeadNumbers() {
        BillFieldChecks.publish(model);
        var descriptor = BillDescriptors.published(model, 1);
        var eligible = descriptor.fields().stream().filter(BillDescriptor.Field::accumulator).toList();
        assertEquals(List.of("amount", "times"), eligible.stream().map(BillDescriptor.Field::id).toList());
        assertFalse(eligible.stream().anyMatch(BillDescriptor.Field::writable));
        assertFalse(descriptor.entries().getFirst().fields().getFirst().accumulator());
    }

    @Test
    void legacyDescriptorDoesNotGrantWriteback() {
        var field = json.readValue("""
                {"id":"old","key":"old","name":"旧字段","type":"INTEGER","options":[],"writable":false,"required":false,"defaulted":false}
                """, BillDescriptor.Field.class);
        assertFalse(field.accumulator());
    }

    @Test
    void preciseDeltaCannotRoundTruncateOrExceedConfiguredLimits() {
        var fields = model.entities().getFirst().fields();
        var amount = fields.getFirst();
        assertEquals("0.01", BillAccumulators.add(amount, null, new BigDecimal("0.0100")).toPlainString());
        assertThrows(BizException.class, () -> BillAccumulators.add(amount, "0.00", new BigDecimal("0.001")));
        assertThrows(BizException.class, () -> BillAccumulators.add(amount, "999.99", new BigDecimal("0.01")));
        assertThrows(BizException.class, () -> BillAccumulators.add(amount, "0.00", BigDecimal.ONE.negate()));
        assertThrows(BizException.class, () -> BillAccumulators.add(fields.get(1), Long.toString(Long.MAX_VALUE), BigDecimal.ONE));
    }
}
