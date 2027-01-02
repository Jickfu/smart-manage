package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillSelectionPlanTests {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SOURCE = """
            {"objectKey":"demo.office.travel","name":"出差申请","operations":["save"],"plugins":[],
            "entities":[{"id":"header","key":"head","name":"申请","fields":[
              {"id":"destination","key":"location","name":"目的地","type":"TEXT"},
              {"id":"amount","key":"amount","name":"金额","type":"DECIMAL"}]},
              {"id":"fees","key":"fees","name":"费用","fields":[
              {"id":"city","key":"location","name":"出发地","type":"TEXT"},
              {"id":"person","key":"person","name":"经办人","type":"USER","rules":{"selection":{
              "base":{"match":"ALL","conditions":[{"attribute":"name","operator":"PREFIX","fieldId":"destination"}]},
              "branches":[{"name":"按金额选择","enabled":true,
              "when":{"match":"ALL","conditions":[{"attribute":"amount","operator":"GE","value":"6000.00"}]},
              "thenGroup":{"match":"ANY","conditions":[{"attribute":"number","operator":"EQ","fieldId":"city"}],
              "groups":[{"match":"ALL","conditions":[{"attribute":"name","operator":"EQ","value":"杭州项目组"}]}]}}]}}}]}]}
            """;

    private BillSelectionPlan plan(String document) {
        var model = JSON.readValue(document, BillDefinitionForm.class);
        var detail = model.entities().getLast();
        var field = detail.fields().getLast();
        BillFieldChecks.draft(field);
        BillSelectionPlan.validate(model, detail, field);
        return new BillSelectionPlan(model, detail, field);
    }

    @Test
    void resolvesHeaderAndSameRowByIdWithSeparateBranchPrerequisites() {
        var plan = plan(SOURCE);
        var inputs = plan.context(Map.of("location", "杭州", "amount", "6000"), Map.of("location", "HZ"));
        assertThat(inputs).containsEntry("city", "HZ").containsEntry("destination", "杭州");
        var predicate = plan.bind(inputs::get, (field, property) -> null).predicate();
        assertThat(predicate.test(Map.of("name", "杭州项目组", "number", "SH")::get)).isTrue();
        assertThat(predicate.test(Map.of("name", "杭州二组", "number", "SH")::get)).isFalse();
        assertThat(predicate.test(Map.of("name", "南京", "number", "HZ")::get)).isFalse();
        var bindings = new ArrayList<String>();
        var sql = predicate.sql(attribute -> "candidate." + attribute, value -> {
            bindings.add(value);
            return "?";
        });
        assertThat(sql).contains(" OR ", " AND ", "candidate.name").doesNotContain("杭州", "HZ");
        assertThat(bindings).containsExactly("杭州", "HZ", "杭州项目组");
        inputs.remove("city");
        assertThrows(BizException.class, () -> plan.bind(inputs::get, (field, property) -> null));
        inputs.remove("amount");
        assertThat(plan.bind(inputs::get, (field, property) -> null).predicate().test(key -> "杭州二组")).isTrue();
        assertThat(new SelectionPredicate.Test("name", "TEXT", "EMPTY", null).test("  ")).isTrue();
    }

    @Test
    void onlyAnActiveExternalAttributePreventsRetainingAnOldSelection() {
        var plan = plan(SOURCE.replace("\"id\":\"city\",\"key\":\"location\",\"name\":\"出发地\",\"type\":\"TEXT\"",
                "\"id\":\"city\",\"key\":\"location\",\"name\":\"机构\",\"type\":\"ORG\"")
                .replace("\"fieldId\":\"city\"", "\"fieldId\":\"city\",\"property\":\"number\""));
        var inputs = plan.context(Map.of("location", "杭州", "amount", "6000"), Map.of("location", "33"));
        assertThat(plan.bind(inputs::get, (field, property) -> "HZ").readsCurrentProperty()).isTrue();
        inputs.put("amount", "500");
        assertThat(plan.bind(inputs::get, (field, property) -> "HZ").readsCurrentProperty()).isFalse();
    }

    @Test
    void keepsFiltersInsidePublishedDefinitionAndRestrictsDerivedFields() {
        var model = plan(SOURCE).model();
        var codec = new BillDefinitionCodec(JSON);
        var encoded = codec.write(model);
        assertThat(codec.read(encoded)).isEqualTo(model);
        assertThat(BillDefinitionCodec.version(model)).isEqualTo(8);
        assertThrows(BizException.class, () -> codec.read(encoded.replace("\"schemaVersion\":8", "\"schemaVersion\":6")));
        var page = BillPageProjection.page(model);
        var settings = page.entities().getLast().fields().getLast().rules();
        assertThat(settings.selection()).isNull();
        assertThat(settings.selectionInputs()).containsExactlyInAnyOrderEntriesOf(Map.of("destination", true, "city", false, "amount", false));
        assertThat(JSON.writeValueAsString(page)).contains("selectionInputs").doesNotContain("杭州项目组", "6000.00");
        var access = BillFieldSecurity.derive(model, new BillFieldAccess(Set.of("amount"), Set.of()));
        assertThat(access.readable("person")).isFalse();
    }

    @Test
    void rejectsInvalidScopeUnsupportedTypesAndCircularBindingsBeforeExecution() {
        assertThrows(BizException.class, () -> plan(SOURCE.replace("\"fieldId\":\"city\"", "\"fieldId\":\"unknown\"")));
        assertThrows(BizException.class, () -> plan(SOURCE.replace("\"fieldId\":\"city\"", "\"fieldId\":\"amount\"")));
        assertThrows(BizException.class, () -> plan(SOURCE.replace("\"base\":", "\"applyToList\":true,\"base\":")));
        var circular = plan(SOURCE.replace("\"fieldId\":\"city\"", "\"fieldId\":\"person\",\"property\":\"number\""));
        assertThat(assertThrows(BizException.class, () -> new BillRulePlan(circular.model(), null))).hasMessageContaining("循环");
        var disabled = plan(SOURCE.replace("\"enabled\":true", "\"enabled\":false"));
        assertThat(BillSelectionPlan.sources(disabled.field().rules().selection())).containsExactly("destination");
    }
}
