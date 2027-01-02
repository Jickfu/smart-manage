package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO.Row;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillActionServicesTests {
    private static final String PLAN = """
            {"objectKey":"sys.base.order","entities":[{"id":"head","key":"head","name":"单头","fields":[]},
            {"id":"products","key":"items","name":"物料","fields":[
                {"id":"total","type":"DECIMAL","name":"订货量","key":"quantity"},
                {"id":"due","type":"DATE","name":"要求交期","key":"requiredDate"},
                {"id":"text","type":"TEXT","name":"物料名称","key":"material"}]},
            {"id":"deliveries","key":"plans","name":"计划","parentEntryId":"products","parentQuantityFieldId":"total","quantityFieldId":"part","fields":[
                {"id":"part","type":"DECIMAL","name":"计划量","key":"quantity"},
                {"id":"day","type":"DATE","name":"交期","key":"deliveryDate"},
                {"id":"memo","type":"TEXT","name":"说明","key":"memo"},
                {"id":"extra","type":"TEXT","name":"补充说明","key":"extra"}]}],
            "commands":[{"id":"fill","name":"补齐","operation":"custom","enabled":true,"positions":["list"],"batchMode":"EACH",
             "handler":"fillRemaining.v1","bindings":{"quantity":"total","date":"due","allocated":"part","targetDate":"day"},
             "steps":[{"id":"trim","entityId":"deliveries","handler":"normalizeText.v1","inputs":{"text":{"kind":"FIELD","source":"text"}},"outputs":{}},
             {"id":"write","entityId":"deliveries","handler":"assignText.v1","inputs":{"value":{"kind":"OUTPUT","source":"trim.text"}},"outputs":{"value":"memo"}}]}]}
            """;
    private final BillActions actions = new BillActions(List.of());
    private final JsonMapper json = JsonMapper.builder().build();
    private final BillDefinitionForm model = json.readValue(PLAN, BillDefinitionForm.class);
    private final BillRuntimeReader.Access access = new BillRuntimeReader.Access(model, 1, 2L, 3L, List.of("save", "command_fill"), BillFieldAccess.UNRESTRICTED);

    private BillRecordVO record(List<Row> plans) {
        var items = List.of(new Row(20L, Map.of("quantity", "10.00", "requiredDate", "2030-05-06", "material", "  同名   甲 ")),
                new Row(10L, Map.of("quantity", "6", "requiredDate", "2030-05-07", "material", "  同名   乙 ")));
        return new BillRecordVO(1L, 2, "PO", LocalDate.of(2030, 5, 1), "A", Map.of(), Map.of("items", items, "plans", plans));
    }

    @Test
    void remainingUsesParentIdentityAndKeepsPriorRowsAndOutputsSeparate() {
        BillActions.structure(model);
        assertThat(BillDefinitionCodec.version(model)).isEqualTo(11);
        var first = new Row(30L, Map.of("quantity", "2.5", "deliveryDate", "2030-05-01"), Map.of(), 20L);
        var second = new Row(31L, Map.of("quantity", "6", "deliveryDate", "2030-05-01"), Map.of(), 10L);
        var operation = model.commands().getFirst();
        var result = actions.prepare(access, record(List.of(second, first)), operation, List.of(), null, true);
        var plans = result.form().entries().get("plans");
        assertThat(plans).hasSize(3);
        assertThat(plans.getFirst().id()).isEqualTo(31L);
        assertThat(plans.getFirst().values()).containsEntry("memo", "同名 乙");
        assertThat(plans.getLast().parentRowId()).isEqualTo(20L);
        assertThat(plans.getLast().values()).containsEntry("quantity", "7.5").containsEntry("deliveryDate", "2030-05-06").containsEntry("memo", "同名 甲");
        assertThat(plans.getLast().values()).containsEntry("extra", null);
        assertThat(result.changes().getFirst().parentPosition()).isOne();
        var updated = plans.stream().map(row -> new Row(row.id() == null ? 32L : row.id(), row.values(), Map.of(), row.parentRowId())).toList();
        assertThat(actions.prepare(access, record(updated), operation, List.of(), null, false).changes()).isEmpty();
        assertThat(first.values()).doesNotContainKey("memo");
        assertThat(actions.allowed(operation, new BillFieldAccess(Set.of("text"), Set.of()))).isFalse();
        assertThat(actions.allowed(operation, new BillFieldAccess(Set.of(), Set.of("day")))).isFalse();
    }

    @Test
    void catalogExposesOnlySupportedInvocationStages() {
        var catalog = actions.catalog();
        assertThat(catalog).filteredOn(item -> item.key().equals(BillRemainingPlan.KEY))
                .singleElement().satisfies(item -> assertThat(item.events()).containsExactly("command.execute"));
        assertThat(catalog).filteredOn(item -> item.key().equals("assignDate.v1"))
                .singleElement().satisfies(item -> assertThat(item.events()).containsExactly("command.service"));
        assertThat(catalog).filteredOn(item -> item.key().equals("normalizeText.v1"))
                .singleElement().satisfies(item -> assertThat(item.events()).containsExactly("command.execute", "command.service"));
    }

    @Test
    void rejectsCyclesProtectedFieldsAndExcessAllocation() {
        var operation = model.commands().getFirst();
        assertThatThrownBy(() -> actions.validate(json.readValue(PLAN.replace("trim.text", "write.value"), BillDefinitionForm.class))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> actions.prepare(access, record(List.of()), operation, List.of("day"), null, false)).isInstanceOf(BizException.class);
        var excess = new Row(99L, Map.of("quantity", "6.01"), Map.of(), 10L);
        assertThatThrownBy(() -> actions.prepare(access, record(List.of(excess)), operation, List.of(), null, false)).isInstanceOf(BizException.class);
    }
}
