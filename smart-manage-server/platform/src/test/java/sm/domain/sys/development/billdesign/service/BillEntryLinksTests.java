package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillEntryLinksTests {
    private final Section parent = new Section("items", "lines", "物料行", "t_demo_items", List.of(quantity("quantity")));
    private final Section child = new Section("plans", "schedules", "交货计划", "t_demo_plans", List.of(quantity("planned")), "items", "quantity", "planned");
    private final BillDefinitionForm model = definition(parent, child);

    private static BillDefinitionForm definition(Section first, Section second) {
        var head = new Section("headId", "head", "单头", "t_demo_sample", List.of());
        return new BillDefinitionForm("demo.office.sample", "订单", List.of(head, first, second), null, List.of(), List.of("save", "submit"), List.of(), null);
    }

    private static Field quantity(String id) {
        return new Field(id, "qty", "数量", "DECIMAL", "amount", true, null, 18, 6, null, null, null, null, null);
    }

    private static BillSaveForm.Row row(String key, String amount, String owner) {
        return new BillSaveForm.Row(null, new java.util.LinkedHashMap<>(Map.<String, Object>of("qty", amount)), null, key, null, owner);
    }

    private BillSaveForm command(BillSaveForm.Row... children) {
        return new BillSaveForm(model.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 10, 1), Map.of(),
                Map.of("lines", List.of(row("second", "3.000001", null), row("first", "3", null)), "schedules", List.of(children)));
    }

    @Test
    void formatAndPublishedStructureRetainTheParentIdentity() {
        BillEntryLinks.definition(model);
        var codec = new BillDefinitionCodec(JsonMapper.builder().build());
        assertEquals(10, BillDefinitionCodec.version(model));
        assertEquals(model, codec.read(codec.write(model)));
        assertEquals("items", BillDescriptors.published(model, 1).entries().getLast().parentEntryId());
        assertEquals("items", BillPageProjection.approval(model).entities().getLast().parentEntryId());
        assertThrows(BizException.class, () -> BillEntryLinks.definition(definition(child, parent)));
        var wrong = new Section(child.id(), child.key(), child.name(), child.tableName(), child.fields(), "items", "planned", "quantity");
        assertThrows(BizException.class, () -> BillEntryLinks.definition(definition(parent, wrong)));
    }

    @Test
    void repeatedValuesReorderingAndDecimalTotalsUseEachRealParent() {
        var valid = command(row("one", "2", "first"), row("two", "3.000001", "second"), row("three", "1", "first"));
        BillEntryLinks.checkRows(model, valid, null);
        BillEntryLinks.verifyQuantities(model, valid);
        var wrong = command(row("one", "3.000001", "first"), row("two", "3", "second"));
        BillEntryLinks.checkRows(model, wrong, null);
        assertThrows(BizException.class, () -> BillEntryLinks.verifyQuantities(model, wrong));
        assertThrows(BizException.class, () -> BillEntryLinks.verifyQuantities(model, command()));
        assertThrows(BizException.class, () -> BillEntryLinks.checkRows(model, command(row("one", "3", "unknown")), null));
        assertThrows(BizException.class, () -> BillEntryLinks.checkRows(model, command(row("first", "3", "first")), null));
    }

    @Test
    void rulesReadTheirParentAndAggregateOnlyOwnedChildren() {
        var subtotal = new Field("subtotal", "subtotal", "已分配", "DECIMAL", "subtotal", false, null, 18, 6, null, null, null, null, null);
        var copied = new Field("copied", "copied", "父行数量", "DECIMAL", "copied", false, null, 18, 6, null, null, null, null, null);
        var items = new Section(parent.id(), parent.key(), parent.name(), parent.tableName(), List.of(quantity("quantity"), subtotal));
        var plans = new Section(child.id(), child.key(), child.name(), child.tableName(), List.of(quantity("planned"), copied), parent.id(), null, null);
        var calculations = List.of(assignment("subtotal", "SUM", "planned"), assignment("copied", "FIELD", "quantity"));
        var configured = new BillDefinitionForm(model.objectKey(), model.name(), List.of(model.entities().getFirst(), items, plans), null, List.of(),
                model.operations(), List.of(), null, false, null, null, null, null, null, calculations, null);
        var input = command(row("one", "2", "first"), row("two", "1.000001", "second"), row("three", "0.5", "first"));
        BillEntryLinks.checkRows(configured, input, null);
        new BillRulePlan(configured, null).calculate(configured, input, null, null, null, BillRulePlan.Phase.FORM_INPUT);
        assertEquals(List.of("1.000001", "2.5"), input.entries().get("lines").stream().map(item -> item.values().get("subtotal")).toList());
        assertEquals(List.of("3", "3.000001", "3"), input.entries().get("schedules").stream().map(item -> item.values().get("copied")).toList());
    }

    private static BillRuleForm assignment(String target, String kind, String source) {
        var value = new BillRuleForm.Value(kind, source, null, null, null, null, null);
        return new BillRuleForm(target, target, true, target, "ASSIGN", null, "ALL", List.of(), value, null, null);
    }

    @Test
    void cannotAttachExistingChildToADifferentParent() {
        var input = command(new BillSaveForm.Row(31L, Map.of("qty", "1"), null, null, null, "first"));
        var history = new BillRecordVO(1L, 0, "bill", input.bizDate(), "A", Map.of(),
                Map.of("schedules", List.of(new BillRecordVO.Row(31L, Map.of("qty", "1"), Map.of(), 11L))));
        assertThrows(BizException.class, () -> BillEntryLinks.checkRows(model, input, history));
    }
}
