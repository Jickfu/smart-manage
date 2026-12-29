package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm.Row;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.system.exception.BizException;
import sm.system.response.PageData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BillReferenceDefaultsTests {
    private static final String MODEL = """
      {"entities":[{"id":"items","key":"items","name":"分录","fields":[
        {"id":"subject","key":"subject","type":"TEXT","name":"摘要",
         "rules":{"defaultSource":"REFERENCE","defaultFieldId":"plan","referenceProperty":"name"}},
        {"id":"start","key":"start","type":"DATE","name":"开始日期",
         "rules":{"defaultSource":"REFERENCE","defaultFieldId":"plan","referenceProperty":"field:begin"}},
        {"id":"period","key":"period","type":"TEXT","name":"月份"},
        {"id":"plan","key":"plan","type":"REFERENCE","target":"BILL","name":"行程",
         "objectRef":{"objectKey":"demo.travel.plan","version":1,"properties":[{"id":"field:begin","name":"开始日期","type":"DATE"}]},
         "rules":{"filter":{"attribute":"field:begin","operator":"PREFIX","fieldId":"period"}}}]}]}
      """;
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillDefinitionForm model = json.readValue(MODEL, BillDefinitionForm.class);
    private final BillReferences references = mock(BillReferences.class);
    private final BillRowRules.Context context = new BillRowRules.Context(17, 3, LocalDate.of(2026, 12, 1), false, Map.of());

    @Test
    void loadsOncePerFilterAndOnlyFillsAbsentNewRowValues() {
        BillFieldChecks.publish(model);
        when(references.options(eq(model), any(), eq(3L), eq(17L))).thenAnswer(invocation -> {
            BillReferenceForm query = invocation.getArgument(1);
            String month = (String) query.getFilterValue();
            var records = query.getIds().stream().map(id -> new BillReferenceVO(id, "NO-" + id, "事项" + id, Map.of("field:begin", month + "-01"))).toList();
            return PageData.of(records.size(), 1, 100, records);
        });
        var cleared = new HashMap<String, Object>(Map.of("plan", "2", "period", "2030-02"));
        cleared.put("subject", null);
        var rows = List.of(new Row(null, Map.of("plan", "1", "period", "2030-02")), new Row(null, cleared),
                new Row(null, Map.of("plan", "3", "period", "2030-03", "start", "2030-03-02")),
                new Row(81L, Map.of("plan", "4", "period", "2030-04")));
        var result = new BillReferenceDefaults(model, context, references).fill(model.entities().getFirst(), rows);
        verify(references, times(2)).options(eq(model), any(), eq(3L), eq(17L));
        assertEquals("事项1", result.getFirst().values().get("subject"));
        assertEquals("2030-02-01", result.getFirst().values().get("start"));
        assertNull(result.get(1).values().get("subject"));
        assertEquals("2030-02-01", result.get(1).values().get("start"));
        assertEquals("事项3", result.get(2).values().get("subject"));
        assertEquals("2030-03-02", result.get(2).values().get("start"));
        assertEquals(rows.getLast(), result.getLast());
        assertEquals(2, rows.getFirst().values().size());
    }

    @Test
    void ignoresHiddenTemporarySelectionBeforeFetchingSnapshots() {
        var definition = json.readValue(MODEL.replace("\"filter\":", """
             "visibleWhen":{"fieldId":"period","operator":"EQ","value":"2030-02"},"filter":
             """), BillDefinitionForm.class);
        var row = new Row(null, Map.of("plan", "1", "period", "2030-03"));
        var section = definition.entities().getFirst();
        var filled = new BillReferenceDefaults(definition, context, references).fill(section, List.of(row));
        var result = BillRowRules.prepare(section, filled.getFirst().values(), null, context);
        assertNull(result.get("plan"));
        assertNull(result.get("subject"));
        assertNull(result.get("start"));
        verifyNoInteractions(references);
    }

    @Test
    void resolvesVisibilityFromOtherSnapshotsBeforeReadingTheReference() {
        var definition = json.readValue("""
                {"entities":[{"id":"head","key":"head","name":"单头","fields":[
                  {"id":"subject","key":"subject","type":"TEXT","name":"事由",
                   "rules":{"defaultSource":"REFERENCE","defaultFieldId":"plan","referenceProperty":"name"}},
                  {"id":"plan","key":"plan","type":"REFERENCE","target":"BILL","name":"行程",
                   "objectRef":{"objectKey":"demo.travel.plan","version":1},
                   "rules":{"visibleWhen":{"fieldId":"categoryName","operator":"EQ","value":"出差"}}},
                  {"id":"categoryName","key":"categoryName","type":"TEXT","name":"类别名称",
                   "rules":{"defaultSource":"REFERENCE","defaultFieldId":"category","referenceProperty":"name"}},
                  {"id":"category","key":"category","type":"BASIC","name":"类别","category":"trip"}]}]}
                """, BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var section = definition.entities().getFirst();
        when(references.options(eq(definition), any(), eq(3L), eq(17L))).thenAnswer(invocation -> {
            BillReferenceForm query = invocation.getArgument(1);
            var records = "category".equals(query.getFieldId())
                    ? List.of(new BillReferenceVO(10L, "A", "出差"), new BillReferenceVO(11L, "B", "其他"))
                    : List.of(new BillReferenceVO(1L, "NO-1", "参会"));
            return PageData.of(records.size(), 1, 100, records);
        });
        var rows = List.of(new Row(null, Map.of("category", "10", "plan", "1")), new Row(null, Map.of("category", "11", "plan", "2")));
        var filled = new BillReferenceDefaults(definition, context, references).fill(section, rows);
        var visible = BillRowRules.prepare(section, filled.getFirst().values(), null, context);
        var hidden = BillRowRules.prepare(section, filled.getLast().values(), null, context);
        assertEquals("参会", visible.get("subject"));
        assertNull(hidden.get("plan"));
        assertNull(hidden.get("subject"));
    }

    @Test
    void copiesOnlyVisibleSnapshotsToOmittedFieldDefaults() {
        var definition = json.readValue("""
                {"entities":[{"id":"head","key":"head","name":"单头","fields":[
                  {"id":"summary","key":"summary","type":"TEXT","name":"摘要",
                   "rules":{"defaultSource":"FIELD","defaultFieldId":"subject"}},
                  {"id":"subject","key":"subject","type":"TEXT","name":"事由","maxLength":3,
                   "rules":{"defaultSource":"REFERENCE","defaultFieldId":"plan","referenceProperty":"name",
                            "visibleWhen":{"fieldId":"categoryName","operator":"EQ","value":"出差"}}},
                  {"id":"plan","key":"plan","type":"USER","name":"经办人"},
                  {"id":"categoryName","key":"categoryName","type":"TEXT","name":"类别名称",
                   "rules":{"defaultSource":"REFERENCE","defaultFieldId":"category","referenceProperty":"name"}},
                  {"id":"category","key":"category","type":"BASIC","name":"类别","category":"trip"}]}]}
                """, BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var section = definition.entities().getFirst();
        when(references.options(eq(definition), any(), eq(3L), eq(17L))).thenAnswer(invocation -> {
            BillReferenceForm query = invocation.getArgument(1);
            var records = "category".equals(query.getFieldId())
                    ? List.of(new BillReferenceVO(10L, "A", "出差"), new BillReferenceVO(11L, "B", "其他"))
                    : List.of(new BillReferenceVO(1L, "NO-1", "员工甲"), new BillReferenceVO(2L, "NO-2", "超长的姓名"));
            return PageData.of(records.size(), 1, 100, records);
        });
        var rows = List.of(new Row(null, Map.of("plan", "2", "category", "11")),
                new Row(null, Map.of("plan", "1", "category", "10")),
                new Row(null, Map.of("plan", "2", "category", "10")),
                new Row(null, Map.of("plan", "1", "category", "11", "summary", "自填")));
        var filled = new BillReferenceDefaults(definition, context, references).fill(section, rows);
        var hidden = BillRowRules.prepare(section, filled.getFirst().values(), null, context);
        assertNull(hidden.get("subject"));
        assertNull(hidden.get("summary"));
        assertEquals("员工甲", BillRowRules.prepare(section, filled.get(1).values(), null, context).get("summary"));
        assertThrows(BizException.class, () -> BillRowRules.prepare(section, filled.get(2).values(), null, context));
        assertEquals("自填", BillRowRules.prepare(section, filled.getLast().values(), null, context).get("summary"));
    }

    @Test
    void explicitValueCanUnlockVisibilityEvenWhenItNormallyComesFromTheReference() {
        var definition = json.readValue(MODEL.replace("\"filter\":", """
             "visibleWhen":{"fieldId":"subject","operator":"NOT_EMPTY"},"filter":
             """), BillDefinitionForm.class);
        BillFieldChecks.publish(definition);
        var row = new Row(null, Map.of("plan", "1", "subject", "自填", "period", "2030-02"));
        when(references.options(eq(definition), any(), eq(3L), eq(17L))).thenReturn(
                PageData.of(1, 1, 100, List.of(new BillReferenceVO(1L, "NO-1", "参会", Map.of("field:begin", "2030-02-03")))));
        var section = definition.entities().getFirst();
        var filled = new BillReferenceDefaults(definition, context, references).fill(section, List.of(row));
        var values = BillRowRules.prepare(section, filled.getFirst().values(), null, context);
        assertEquals("自填", values.get("subject"));
        assertEquals("2030-02-03", values.get("start"));
    }

    @Test
    void filtersByComputedTotalBeforeCopyingTheName() {
        var definition = json.readValue("""
            {"plugins":[],"entities":[{"id":"main","key":"head","name":"单头","fields":[
              {"id":"total","key":"total","type":"DECIMAL","name":"合计","rules":{"sumFieldId":"amount"}},
              {"id":"user","key":"employee","type":"USER","name":"员工",
               "rules":{"filter":{"attribute":"number","operator":"EQ","fieldId":"total"}}},
              {"id":"label","key":"label","type":"TEXT","name":"姓名",
               "rules":{"defaultSource":"REFERENCE","defaultFieldId":"user","referenceProperty":"name"}}]},
              {"id":"lines","key":"lines","name":"明细","fields":[{"id":"amount","key":"amount","type":"DECIMAL","name":"数量"}]}]}
            """, BillDefinitionForm.class);
        when(references.options(eq(definition), any(), eq(3L), eq(17L))).thenAnswer(invocation -> {
            BillReferenceForm query = invocation.getArgument(1);
            assertEquals("3", query.getFilterValue());
            return PageData.of(1, 1, 100, List.of(new BillReferenceVO(1L, "3", "员工甲")));
        });
        var rows = List.of(new Row(null, Map.of("amount", "1")), new Row(null, Map.of("amount", "2")));
        var command = new BillSaveForm("demo.travel.report", 1, 3L, null, null, context.date(),
                Map.of("employee", "1", "total", "999"), Map.of("lines", rows));
        var result = BillValues.prepare(definition, command, false, 17L, null, references);
        assertEquals("员工甲", result.values().get("label"));
        assertEquals("3", result.values().get("total"));
    }

    @Test
    void rejectsMutuallyBlockedReferenceFiltersEvenWithoutPropertyDefaults() {
        var invalid = json.readValue("""
                {"entities":[{"id":"head","key":"head","name":"单头","fields":[
                  {"id":"buyer","key":"buyer","type":"USER","name":"采购员",
                   "rules":{"filter":{"attribute":"id","operator":"EQ","fieldId":"manager"}}},
                  {"id":"manager","key":"manager","type":"USER","name":"经理",
                   "rules":{"filter":{"attribute":"id","operator":"EQ","fieldId":"buyer"}}}]}]}
                """, BillDefinitionForm.class);
        assertTrue(assertThrows(BizException.class, () -> BillFieldChecks.publish(invalid)).getMessage().contains("循环依赖"));
    }

    @Test
    void rejectsInvalidPropertyTypesAndIndirectFilterCycles() {
        var cycle = MODEL.replace("\"name\":\"月份\"", "\"name\":\"月份\",\"rules\":{\"defaultSource\":\"FIELD\",\"defaultFieldId\":\"subject\"}");
        var failure = assertThrows(BizException.class, () -> BillFieldChecks.publish(json.readValue(cycle, BillDefinitionForm.class)));
        assertTrue(failure.getMessage().contains("循环依赖"));
        for (var invalid : List.of(MODEL.replace("field:begin", "field:other").replace("field:other\",\"name", "field:begin\",\"name"),
                MODEL.replace("\"type\":\"DATE\",\"name\"", "\"type\":\"DECIMAL\",\"name\""),
                MODEL.replace("\"type\":\"REFERENCE\"", "\"type\":\"MULTI_REFERENCE\""),
                MODEL.replace("\"referenceProperty\":\"name\"", "\"referenceProperty\":\"name\",\"readOnly\":true"))) {
            assertThrows(BizException.class, () -> BillFieldChecks.publish(json.readValue(invalid, BillDefinitionForm.class)));
        }
    }
}
