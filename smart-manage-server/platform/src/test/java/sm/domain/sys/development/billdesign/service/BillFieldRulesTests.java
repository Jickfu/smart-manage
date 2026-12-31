package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillFieldRulesTests {
    private final BillReferences references = org.mockito.Mockito.mock(BillReferences.class);
    private static final String MODEL = """
        {"objectKey":"verify.travel.claim","name":"申请","operations":["save","submit"],"plugins":[],"listFields":["trip"],"entities":[
            {"id":"header","key":"head","name":"基本信息","tableName":"t_verify_claim","fields":[
                {"id":"trip","key":"trip","name":"往返","type":"BOOLEAN","column":"trip","rules":{"defaultValue":false}},
                {"id":"start","key":"start","name":"出发日","type":"DATE","column":"start_date","rules":{"defaultSource":"BIZ_DATE"}},
                {"id":"end","key":"end","name":"返程日","type":"DATE","column":"end_date",
                    "rules":{"minFieldId":"start","visibleWhen":{"fieldId":"trip","operator":"EQ","value":true},"requiredWhen":{"fieldId":"trip","operator":"EQ","value":true}}},
                {"id":"owner","key":"owner","name":"申请人","type":"USER","column":"owner_id","rules":{"defaultSource":"USER","readOnly":true}},
                {"id":"reason","key":"reason","name":"事由","type":"TEXT","column":"reason","rules":{"minLength":2,"submitRequired":true}},
                {"id":"kind","key":"kind","name":"类型","type":"ENUM","column":"kind","options":[{"value":"work","label":"工作"},{"value":"other","label":"其他","disabled":true}],
                    "rules":{"defaultValue":"work"}},
                {"id":"tags","key":"tags","name":"标签","type":"MULTI_ENUM","column":"tags","options":[{"value":"air","label":"飞机"},{"value":"rail","label":"高铁"}]},
                {"id":"total","key":"total","name":"总额","type":"DECIMAL","column":"total","rules":{"sumFieldId":"cost","max":"200"}}]},
            {"id":"detail","key":"expenses","name":"费用","tableName":"t_verify_claim_cost","fields":[
                {"id":"cost","key":"cost","name":"费用","type":"DECIMAL","column":"cost","rules":{"min":"0","max":"150"}}]}]}
        """;
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillDefinitionForm model = json.readValue(MODEL, BillDefinitionForm.class);

    @Test
    void dynamicRangeViolationsOnlyNameTheOtherFieldAndFixedLimitsStayVisible() {
        var input = values();
        input.put("trip", true);
        input.put("end", "2026-11-30");
        assertEquals("参数异常：返程日不能小于出发日", assertThrows(BizException.class, () -> prepare(input, false, null)).getMsg());
        var fixed = json.readValue(MODEL.replace("\"minFieldId\":\"start\"", "\"min\":\"2026-12-01\""), BillDefinitionForm.class);
        assertEquals("参数异常：返程日不能小于2026-12-01", assertThrows(BizException.class, () -> prepare(fixed, input, false, null)).getMsg());
        var upper = json.readValue(MODEL.replace("minFieldId", "maxFieldId"), BillDefinitionForm.class);
        input.put("end", "2026-12-02");
        assertEquals("参数异常：返程日不能大于出发日", assertThrows(BizException.class, () -> prepare(upper, input, false, null)).getMsg());
    }

    @Test
    void publicationRejectsInvalidChoicesBindingsAndRanges() {
        BillFieldChecks.publish(model);
        reject("\"value\":\"rail\"", "\"value\":\"air\"");
        reject("\"defaultValue\":\"work\"", "\"defaultValue\":\"other\"");
        reject("\"minFieldId\":\"start\"", "\"minFieldId\":\"cost\"");
        reject("\"sumFieldId\":\"cost\"", "\"sumFieldId\":\"start\"");
        reject("\"defaultSource\":\"USER\"", "\"defaultSource\":\"FIELD\",\"defaultFieldId\":\"owner\"");
        reject("\"min\":\"0\"", "\"min\":\"151\"");
        reject("\"type\":\"USER\"", "\"type\":\"REFERENCE\",\"target\":\"t_sys_user\"");
    }

    private void reject(String token, String replacement) {
        var invalid = json.readValue(MODEL.replace(token, replacement), BillDefinitionForm.class);
        assertThrows(BizException.class, () -> BillFieldChecks.publish(invalid));
    }

    @Test
    void minimumSelectionAndFixedDefaultChainsCannotLeaveAnUnwritableNewRow() {
        reject("\"column\":\"tags\"", "\"column\":\"tags\",\"rules\":{\"minCount\":1,\"readOnly\":true}");
        reject("\"column\":\"tags\"", "\"column\":\"tags\",\"rules\":{\"minCount\":1,\"hidden\":true}");
        String fields = """
                {"entities":[{"key":"head","fields":[
                    {"id":"source","name":"原选项","type":"MULTI_ENUM","options":[{"value":"air","label":"飞机"},{"value":"rail","label":"高铁"}],
                     "rules":{"readOnly":true,"defaultValue":["air","rail"]}},
                    {"id":"target","name":"目标","type":"MULTI_ENUM","options":[{"value":"air","label":"飞机"},{"value":"rail","label":"高铁"}],
                     "rules":{"readOnly":true,"maxCount":1,"defaultSource":"FIELD","defaultFieldId":"source"}}]}]}
                """;
        var invalid = json.readValue(fields, BillDefinitionForm.class);
        assertTrue(assertThrows(BizException.class, () -> BillFieldChecks.publish(invalid)).getMessage().contains("目标"));
        BillFieldChecks.publish(json.readValue(fields.replace("\"maxCount\":1", "\"maxCount\":2"), BillDefinitionForm.class));
        BillFieldChecks.publish(json.readValue(fields.replaceFirst("\"readOnly\":true", "\"readOnly\":false"), BillDefinitionForm.class));
    }

    @Test
    void enumDefaultMatchesEnabledCodesRatherThanLabelsOrDisplayOrder() {
        String template = """
                {"entities":[{"key":"head","fields":[
                    {"id":"source","name":"来源","type":"ENUM","options":[{"value":"work","label":"工作"},{"value":"rest","label":"休息","disabled":true}]},
                    {"id":"target","name":"目标","type":"ENUM","options":[{"value":"rest","label":"休假"},{"value":"work","label":"公务"}],
                     "rules":{"readOnly":true,"defaultSource":"FIELD","defaultFieldId":"source"}}]}]}
                """;
        for (String type : List.of("ENUM", "MULTI_ENUM")) {
            String valid = template.replace("ENUM", type);
            BillFieldChecks.publish(json.readValue(valid, BillDefinitionForm.class));
            String disabled = valid.replace("\"label\":\"公务\"", "\"label\":\"公务\",\"disabled\":true");
            assertTrue(assertThrows(BizException.class, () -> BillFieldChecks.publish(json.readValue(disabled, BillDefinitionForm.class))).getMessage().contains("启用编码"));
        }
    }

    @Test
    void membershipConditionComparesOneSelectionEvenWhenTheFieldRequiresTwo() {
        var definition = json.readValue(MODEL.replace("\"column\":\"tags\"", "\"column\":\"tags\",\"rules\":{\"minCount\":2}")
                .replace("\"submitRequired\":true", "\"requiredWhen\":{\"fieldId\":\"tags\",\"operator\":\"CONTAINS\",\"value\":\"air\"}"), BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var initial = prepare(values(), false, null);
        assertThrows(BizException.class, () -> BillValues.verify(definition, initial, false));
        initial.values().put("reason", "外勤");
        BillValues.verify(definition, initial, false);
        initial.values().put("tags", List.of("rail"));
        assertThrows(BizException.class, () -> BillValues.verify(definition, initial, false));
    }

    @Test
    void initializeNewValuesAndRecomputeTotalsWithoutTreatingFalseOrZeroAsEmpty() {
        var input = values();
        input.put("total", "9999");
        var command = prepare(input, false, null);
        assertEquals(false, command.values().get("trip"));
        assertEquals("81", command.values().get("owner"));
        assertEquals("2026-12-01", command.values().get("start"));
        assertEquals("work", command.values().get("kind"));
        assertEquals("10.03", command.values().get("total"));
        assertEquals(List.of("rail", "air"), command.values().get("tags"));
        assertNull(command.values().get("end"));
        assertThrows(BizException.class, () -> prepare(input, true, null));
        input.put("reason", "出差");
        input.put("kind", null);
        assertNull(prepare(input, true, null).values().get("kind"));
        input.put("owner", "18");
        assertThrows(BizException.class, () -> prepare(input, true, null));
        command.values().put("total", "0");
        assertThrows(BizException.class, () -> BillValues.verify(model, command, false));
    }

    @Test
    void returningDateRequiredForRoundTripsAndHiddenEditsCannotOverwriteSavedValue() {
        var input = values();
        input.put("trip", true);
        assertThrows(BizException.class, () -> prepare(input, false, null));
        input.put("end", "2026-11-30");
        assertThrows(BizException.class, () -> prepare(input, false, null));
        input.put("end", "2026-12-02");
        var round = prepare(input, false, null);
        var old = previous(round);
        var single = new HashMap<>(round.values());
        single.put("trip", false);
        single.put("end", "2027-01-01");
        assertEquals("2026-12-02", prepare(single, false, old).values().get("end"));
        assertNull(prepare(single, false, null).values().get("end"));
    }

    @Test
    void hiddenDateClearsOnlyForEnabledActionAndChangedTrigger() {
        var input = values();
        input.put("trip", true);
        input.put("end", "2026-12-02");
        input.put("reason", "出差");
        var round = prepare(input, false, null);
        var old = previous(round);
        var single = new HashMap<>(round.values());
        single.put("trip", false);
        single.put("end", null);
        var enabled = clearAction(MODEL, "trip", "end", true);
        assertNull(prepare(enabled, single, true, old).values().get("end"));
        assertEquals("2026-12-02", prepare(single, false, old).values().get("end"));
        assertEquals("2026-12-02", prepare(clearAction(MODEL, "trip", "end", false), single, false, old).values().get("end"));
        assertEquals("2026-12-02", prepare(clearAction(MODEL, "start", "end", true), single, false, old).values().get("end"));
        single.put("end", "2027-02-01");
        assertEquals("2026-12-02", prepare(enabled, single, false, old).values().get("end"));
        single.put("end", null);
        old.values().put("trip", false);
        assertEquals("2026-12-02", prepare(enabled, single, false, old).values().get("end"));
    }

    @Test
    void blankReadonlyDefaultsAndPreviouslyBlankTextMatchTheEmptyInputOnly() {
        String source = MODEL.replace("\"minLength\":2,\"submitRequired\":true", "\"readOnly\":true,\"defaultValue\":\"  \"");
        var definition = json.readValue(source, BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var command = prepare(definition, values(), true, null);
        assertNull(command.values().get("reason"));
        var saved = previous(command);
        var input = new HashMap<>(command.values());
        saved.values().put("reason", "\t　");
        assertNull(prepare(definition, input, true, saved).values().get("reason"));
        saved.values().put("reason", " 说明 ");
        input.put("reason", "说明");
        assertThrows(BizException.class, () -> prepare(definition, input, true, saved));
    }

    @Test
    void hiddenDetailAmountUsesRestoredSourceBeforeSummingRegardlessOfFieldOrder() {
        var definition = json.readValue(MODEL.replace("\"min\":\"0\",\"max\":\"150\"}}", """
                "defaultSource":"FIELD","defaultFieldId":"original",
                "visibleWhen":{"fieldId":"transport","operator":"EQ","value":true}}},
                {"id":"original","key":"original","name":"原金额","type":"DECIMAL","column":"original",
                 "rules":{"visibleWhen":{"fieldId":"transport","operator":"EQ","value":true}}},
                {"id":"transport","key":"transport","name":"交通","type":"BOOLEAN","column":"transport"}
                """), BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var main = values();
        main.put("reason", "出差");
        var row = new BillSaveForm.Row(null, Map.of("cost", "199.50", "original", "150.00", "transport", false));
        var form = new BillSaveForm(model.objectKey(), 1, 41L, null, null, LocalDate.of(2030, 1, 4), main, Map.of("expenses", List.of(row)));
        var prepared = BillValues.prepare(definition, form, true, 81, null, references);
        assertNull(prepared.entries().get("expenses").getFirst().values().get("cost"));
        assertEquals("0", prepared.values().get("total"));
    }

    @Test
    void readonlyDateFollowsTheSubmittedBusinessDateOnlyForNewRows() {
        var definition = json.readValue(MODEL.replace("\"defaultSource\":\"BIZ_DATE\"", "\"readOnly\":true,\"defaultSource\":\"BIZ_DATE\""), BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var input = values();
        input.put("start", "2026-12-01");
        var saved = prepare(definition, input, false, null);
        var nextDate = LocalDate.of(2026, 12, 2);
        var previous = previous(saved);
        var update = new BillSaveForm(definition.objectKey(), 1, 41L, previous.id(), previous.version(), nextDate, saved.values(), saved.entries());
        assertEquals("2026-12-01", BillValues.prepare(definition, update, false, 81, previous, references).values().get("start"));
        input.put("start", "2026-12-02");
        assertThrows(BizException.class, () -> prepare(definition, input, false, null));
    }

    @Test
    void detailClearUsesTheOriginalRowAndNumericEquality() {
        var definition = clearAction(MODEL.replace("\"max\":\"150\"}}", """
                "max":"150"}},
                {"id":"detailTags","key":"detailTags","name":"明细标签","type":"MULTI_ENUM","column":"detail_tags","options":[{"value":"rail","label":"高铁"}],
                 "rules":{"visibleWhen":{"fieldId":"cost","operator":"EQ","value":"10"}}}
                """), "cost", "detailTags", true);
        BillFieldChecks.publish(definition);
        var main = prepare(values(), false, null);
        var original = List.of(new BillRecordVO.Row(11L, Map.of("cost", "10.00", "detailTags", List.of("rail"))),
                new BillRecordVO.Row(12L, Map.of("cost", "0.00", "detailTags", List.of("rail"))));
        var old = new BillRecordVO(51L, 0, "51", main.bizDate(), "A", main.values(), Map.of("expenses", original));
        var next = List.of(new BillSaveForm.Row(12L, Map.of("cost", "0", "detailTags", List.of())),
                new BillSaveForm.Row(11L, Map.of("cost", "0", "detailTags", List.of())));
        var form = new BillSaveForm(definition.objectKey(), 1, 41L, old.id(), old.version(), old.bizDate(), old.values(), Map.of("expenses", next));
        var result = BillValues.prepare(definition, form, false, 81, old, references).entries().get("expenses");
        assertEquals(List.of("rail"), result.getFirst().values().get("detailTags"));
        assertEquals(List.of(), result.getLast().values().get("detailTags"));
    }

    private BillDefinitionForm clearAction(String source, String trigger, String target, boolean enabled) {
        String binding = """
                "plugins":[{"id":"clear","key":"clearValue","enabled":%s,"event":"form.change","triggerId":"%s","bindings":{"target":"%s"}}]
                """.formatted(enabled, trigger, target);
        return json.readValue(source.replace("\"plugins\":[]", binding), BillDefinitionForm.class);
    }

    @Test
    void disabledItemsMayOnlyBeRetainedOnOriginalDraft() {
        var input = values();
        var saved = prepare(input, false, null);
        saved.values().put("kind", "other");
        var old = previous(saved);
        assertEquals("other", prepare(saved.values(), false, old).values().get("kind"));
        assertThrows(BizException.class, () -> prepare(saved.values(), false, null));
        saved.values().put("reason", "工作");
        assertThrows(BizException.class, () -> prepare(saved.values(), true, old));
        for (var invalid : List.of(List.of("rail", "rail"), List.of("missing"), List.of(4))) {
            input.put("tags", invalid);
            assertThrows(BizException.class, () -> prepare(input, false, null));
        }
        assertTrue(BillValues.empty(List.of()));
    }

    private Map<String, Object> values() {
        Map<String, Object> result = new HashMap<>();
        result.put("end", null);
        result.put("reason", null);
        result.put("tags", List.of("rail", "air"));
        return result;
    }

    private BillRecordVO previous(BillSaveForm saved) {
        return new BillRecordVO(51L, 0, "51", saved.bizDate(), "A", new HashMap<>(saved.values()), Map.of("expenses", List.of()));
    }

    private BillSaveForm prepare(Map<String, Object> input, boolean submit, BillRecordVO old) {
        return prepare(model, input, submit, old);
    }

    private BillSaveForm prepare(BillDefinitionForm definition, Map<String, Object> input, boolean submit, BillRecordVO old) {
        var rows = List.of(new BillSaveForm.Row(null, Map.of("cost", "0.00")), new BillSaveForm.Row(null, Map.of("cost", "10.01")), new BillSaveForm.Row(null, Map.of("cost", "0.02")));
        var form = new BillSaveForm(model.objectKey(), 1, 41L, old == null ? null : old.id(), old == null ? null : old.version(), LocalDate.of(2026, 12, 1), input, Map.of("expenses", rows));
        return BillValues.prepare(definition, form, submit, 81, old, references);
    }
}
