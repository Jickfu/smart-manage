package sm.domain.sys.development.billdesign.service;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillDraftCompatibilityTests {
    private static final String SECTION = """
            {"id":"head","key":"head","name":"单头","fields":[
              {"id":"reason","key":"reason","name":"事由","type":"TEXT","rules":{"submitRequired":true,"readOnlyWhen":{"fieldId":"kind","operator":"NOT_EMPTY"}}},
              {"id":"kind","key":"kind","name":"类型","type":"TEXT","rules":{"readOnlyWhen":{"fieldId":"reason","operator":"EMPTY"}}}]}
            """;

    @Test
    void distinguishesMutuallyLockedFieldsFromConditionsTheUserCanResolve() {
        var json = JsonMapper.builder().build();
        var section = json.readValue(SECTION, Section.class);
        var values = Map.<String, Object>of("kind", "出差");
        var locked = BillRowRules.lockedFields(section, section.fields(), values, Set.of(), Map.of());
        assertEquals(Set.of("reason", "kind"), locked);
        assertFalse(BillRowRules.blocksUpgrade(section, section.fields().getFirst(), values, false, locked));
        assertTrue(BillRowRules.blocksUpgrade(section, section.fields().getFirst(), values, true, locked));

        var editable = json.readValue(SECTION.replace("\"EMPTY\"", "\"NOT_EMPTY\""), Section.class);
        assertTrue(BillRowRules.lockedFields(editable, editable.fields(), values, Set.of(), Map.of()).isEmpty());
        assertEquals(Set.of("kind", "reason"), BillRowRules.lockedFields(editable, editable.fields(), values, Set.of("kind"), Map.of()));
    }
}
