package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillRulePlanTests {
    private static final String MODEL = """
            {"objectKey":"demo.office.travel","name":"出差申请","operations":["save","submit"],"plugins":[],
              "entities":[{"id":"header","key":"head","name":"单头","fields":[
                 {"id":"start","key":"start","type":"DATE","name":"开始日期"},
                 {"id":"limit","key":"limit","type":"INTEGER","name":"限额"},
                 {"id":"total","key":"total","type":"INTEGER","name":"合计","rules":{"sumFieldId":"days"}}]},
                {"id":"item","key":"lines","name":"行程","fields":[
                 {"id":"end","key":"end","type":"DATE","name":"结束日期"},
                 {"id":"days","key":"days","type":"INTEGER","name":"天数","required":true}]}],
              "rules":[
                {"id":"check","name":"超标检查","targetId":"days","action":"CHECK","stage":"SUBMIT","enabled":true,
                 "conditions":[{"fieldId":"days","operator":"GT","otherId":"limit"}],"match":"ALL","message":"超过出差天数上限"},
                {"id":"duration","name":"计算天数","targetId":"days","action":"ASSIGN","enabled":true,"match":"ALL",
                 "conditions":[{"fieldId":"end","operator":"NOT_EMPTY"}],
                 "whenTrue":{"kind":"FUNCTION","key":"daysBetween.v1","arguments":[{"kind":"FIELD","fieldId":"start"},{"kind":"FIELD","fieldId":"end"}]},
                 "whenFalse":{"kind":"LITERAL","literal":"0"}}]}
            """;
    private static final DefaultFormulaCatalog FUNCTIONS = new DefaultFormulaCatalog();

    private static BillDefinitionForm definition(String json) {
        return JsonMapper.builder().build().readValue(json, BillDefinitionForm.class);
    }

    @Test
    void usesOnlyCalculatedValuesRecomputesAfterChangesAndReportsOffendingRowOnSubmit() {
        var model = definition(MODEL);
        var plan = new BillRulePlan(model, FUNCTIONS);
        var command = new BillSaveForm(model.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 1, 1),
                Map.of("start", "2026-01-01", "limit", "2"),
                Map.of("lines", List.of(new BillSaveForm.Row(null, Map.of("end", "2026-01-01", "days", "450")),
                        new BillSaveForm.Row(null, Map.of("end", "2026-01-04")))));
        var prepared = BillValues.prepare(model, command, false, 9L, null, null);
        plan.calculate(model, prepared, null, null, BillValues.context(model, prepared, false, 9L), BillRulePlan.Phase.FORM_INPUT);
        assertThat(prepared.values()).containsEntry("total", "3");
        assertThat(prepared.entries().get("lines").getFirst().values()).containsEntry("days", "0");
        plan.verify(prepared, null, BillValues.context(model, prepared, false, 9L), List.of());
        var failure = assertThrows(BizException.class, () -> plan.verify(prepared, null, BillValues.context(model, prepared, true, 9L), List.of()));
        assertThat(failure.getMsg()).contains("行程第2行", "天数", "超标检查", "超过出差天数上限");
        prepared.entries().get("lines").getLast().values().put("end", "2026-01-03");
        plan.calculate(model, prepared, null, null, BillValues.context(model, prepared, false, 9L), BillRulePlan.Phase.AFTER_PLUGIN);
        plan.verify(prepared, null, BillValues.context(model, prepared, true, 9L), List.of());
        BillValues.verify(model, prepared, true);
        assertThat(prepared.values()).containsEntry("total", "2");
    }

    @Test
    void existingVisibilityAndReadOnlyAreEvaluatedOnlyAfterTheirCalculatedInput() {
        var template = """
                {"objectKey":"demo.office.travel","name":"出差申请","operations":["save"],"plugins":[],
                 "entities":[{"id":"header","key":"head","name":"单头","fields":[
                    {"id":"note","key":"note","type":"TEXT","name":"事由","rules":{"visibleWhen":{"fieldId":"mode","operator":"EQ","value":"是"}}},
                    {"id":"mode","key":"mode","type":"TEXT","name":"启用说明"}]}],
                 "rules":[{"id":"derive","name":"启用说明","targetId":"mode","action":"ASSIGN","enabled":true,"match":"ALL","conditions":[],
                           "whenTrue":{"kind":"LITERAL","literal":"是"}}]}
                """;
        var input = new BillSaveForm("demo.office.travel", 1, 1L, null, null, LocalDate.of(2026, 1, 1),
                Map.of("note", "出差", "mode", "否"), Map.of());
        var model = definition(template);
        var prepared = BillValues.prepare(model, input, false, 9L, null, null);
        var context = BillValues.context(model, prepared, false, 9L);
        new BillRulePlan(model, FUNCTIONS).calculate(model, prepared, null, null, context, BillRulePlan.Phase.FORM_INPUT);
        assertThat(prepared.values()).containsEntry("mode", "是").containsEntry("note", "出差");

        var locked = definition(template.replace("visibleWhen", "readOnlyWhen"));
        var command = BillValues.prepare(locked, input, false, 9L, null, null);
        var plan = new BillRulePlan(locked, FUNCTIONS);
        assertThat(assertThrows(BizException.class, () -> plan.calculate(locked, command, null, null, context, BillRulePlan.Phase.FORM_INPUT)).getMsg()).contains("事由", "只读");
    }

    @Test
    void pushChecksRequiredFieldsThatCanNoLongerBeUpdatedAfterCreation() {
        var model = definition("""
                {"objectKey":"demo.office.expense","name":"报销","operations":["save","submit"],"plugins":[],
                 "entities":[{"id":"header","key":"head","name":"单头","fields":[
                    {"id":"note","key":"note","type":"TEXT","name":"事由"}]}],
                 "rules":[{"id":"reason","name":"填写事由","targetId":"note","action":"REQUIRED","stage":"SUBMIT","enabled":true,"match":"ALL","conditions":[]}]}
                """);
        var command = new BillSaveForm(model.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 1, 1), Map.of("note", ""), Map.of());
        var plan = new BillRulePlan(model, FUNCTIONS);
        var context = BillValues.context(model, command, false, 9L);
        plan.verify(command, null, context, List.of());
        assertThat(assertThrows(BizException.class, () -> plan.verify(command, null, context, List.of("note"))).getMsg()).contains("事由", "必填");
    }

    @Test
    void pushRejectsOnlyChecksThatAreAlreadyDeterminedByFrozenValues() {
        var model = definition("""
                {"objectKey":"demo.office.expense","name":"报销","operations":["save","submit"],"plugins":[],
                 "entities":[{"id":"header","key":"head","name":"单头","fields":[
                    {"id":"count","key":"count","type":"INTEGER","name":"次数"},
                    {"id":"note","key":"note","type":"TEXT","name":"事由"}]}],
                 "rules":[{"id":"positive","name":"次数校验","targetId":"note","action":"CHECK","stage":"SUBMIT","message":"请调整次数",
                   "enabled":true,"match":"ALL","conditions":[{"fieldId":"count","operator":"EQ","literal":"0"}]}]}
                """);
        var draft = new BillSaveForm(model.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 1, 1), Map.of("count", "0"), Map.of());
        var plan = new BillRulePlan(model, FUNCTIONS);
        var context = BillValues.context(model, draft, false, 9L);
        plan.verify(draft, null, context, List.of());
        plan.verify(draft, null, context, List.of("note"));
        assertThat(assertThrows(BizException.class, () -> plan.verify(draft, null, context, List.of("count"))).getMsg()).contains("次数校验", "请调整次数");
        plan.verify(draft.withData(Map.of("count", "1"), Map.of()), null, context, List.of("count"));
    }

    @Test
    void detectsCycleThroughExistingSumAndRejectsBadScopeAndMissingFunctions() {
        var cycle = definition(MODEL.replace("\"fieldId\":\"end\",\"operator\"", "\"fieldId\":\"total\",\"operator\""));
        assertThat(assertThrows(BizException.class, () -> new BillRulePlan(cycle, FUNCTIONS)).getMsg()).contains("循环", "天数", "合计");
        var unavailable = definition(MODEL.replace("daysBetween.v1", "missing.v2"));
        assertThrows(BizException.class, () -> new BillRulePlan(unavailable, FUNCTIONS));
        var invalid = definition(MODEL.replace("\"targetId\":\"days\",\"action\":\"CHECK\"", "\"targetId\":\"limit\",\"action\":\"CHECK\""));
        assertThat(assertThrows(BizException.class, () -> new BillRulePlan(invalid, FUNCTIONS)).getMsg()).contains("汇总");
        var wrongStage = definition(MODEL.replace("\"action\":\"ASSIGN\"", "\"action\":\"ASSIGN\",\"stage\":\"SUBMIT\""));
        assertThrows(BizException.class, () -> new BillRulePlan(wrongStage, FUNCTIONS));
    }
}
