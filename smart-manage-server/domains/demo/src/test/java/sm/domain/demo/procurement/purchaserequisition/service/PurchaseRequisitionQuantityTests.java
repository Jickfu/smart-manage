package sm.domain.demo.procurement.purchaserequisition.service;

import java.math.BigDecimal;
import java.util.Collections;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionEntryVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PurchaseRequisitionQuantityTests {
    @Test
    void entryValidationRejectsNullRowsAndOversizedValuesBeforePersistence() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var form = new PurchaseRequisitionSaveForm();
            form.setEntries(Collections.singletonList(null));
            assertTrue(validator.validate(form).stream()
                    .anyMatch(violation -> "采购明细不能为空".equals(violation.getMessage())));
            var entry = new PurchaseRequisitionEntryForm();
            entry.setUnit("件".repeat(32));
            assertTrue(validator.validateProperty(entry, "unit").isEmpty());
            entry.setUnit("件".repeat(33));
            assertFalse(validator.validateProperty(entry, "unit").isEmpty());
        }
    }

    @Test
    void decimalStringRoundTripsWithoutLosingSignificantDigits() {
        var mapper = JsonMapper.builder().build();
        var entry = new PurchaseRequisitionEntryVO();
        entry.setQuantity(new BigDecimal("9999999999999.999999"));
        var quantity = mapper.valueToTree(entry).get("quantity");
        assertTrue(quantity.isString());
        var form = mapper.readValue("{\"quantity\":" + quantity + "}", PurchaseRequisitionEntryForm.class);
        assertEquals(entry.getQuantity(), form.getQuantity());
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validateProperty(form, "quantity").isEmpty());
            for (var invalid : new String[]{"10000000000000", "1.0000001", "0", "-1"}) {
                form.setQuantity(new BigDecimal(invalid));
                assertFalse(validator.validateProperty(form, "quantity").isEmpty());
            }
        }
    }
}
