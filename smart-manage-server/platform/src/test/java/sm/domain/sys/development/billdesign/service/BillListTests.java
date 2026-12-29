package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.form.BillListView.Column;
import sm.domain.sys.development.billdesign.model.form.BillListView.Filter;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillListTests {
    static final String KEY = "verify.office.request";
    static final String TABLE = "t_verify_list_" + UUID.randomUUID().toString().substring(0, 8);

    static BillDefinitionForm definition(boolean detail, boolean separate, List<Filter> fixed) {
        var head = new Section("header", "head", "单头", TABLE, List.of(
                new Field("subject", "subject", "主题", "TEXT", "order", false, 100, null, null, null, null, null, null, null),
                new Field("labels", "labels", "标签", "MULTI_ENUM", "labels", false, null, null, null, null,
                        List.of(new BillDefinitionForm.Choice("A", "甲", false), new BillDefinitionForm.Choice("B", "乙", false)), null, null, null),
                new Field("people", "people", "人员", "MULTI_REFERENCE", "people", false, null, null, null, null, null, "USER", null, null)));
        var cost = new Section("items", "cost", "费用", TABLE + "_cost", List.of(
                new Field("description", "description", "说明", "TEXT", "order", false, 100, null, null, null, null, null, null, null),
                new Field("amount", "amount", "金额", "DECIMAL", "amount", false, null, 16, 2, null, null, null, null, null)));
        List<Column> columns = List.of(
                new Column("title", "subject", null, null, null, null, null, null, true, true, false, false),
                new Column("person", "people.number", null, null, null, null, null, null, false, false, false, false),
                new Column("tags", "labels", null, null, null, null, null, null, false, false, true, false),
                new Column("sum", "amount", null, null, null, null, null, detail ? null : "SUM", false, true, true, false));
        var view = new BillListView(columns, List.of("sys:number", "subject", "description"), "CONTAINS", List.of("labels", "sys:bizDate"),
                List.of("amount", "description", "people"), fixed, List.of(), detail ? "items" : null, "sum", "DESC", separate);
        return new BillDefinitionForm(KEY, "申请", List.of(head, cost), null, List.of("subject"), List.of("save"), List.of(), view);
    }

    @Test
    void validatesPathsOperatorsAndValuesBeforeRelease() {
        assertDoesNotThrow(() -> BillListChecks.validate(definition(false, false, List.of(new Filter("amount", "GE", List.of("0.1")))), true));
        assertThrows(BizException.class, () -> BillListChecks.validate(definition(false, false, List.of(new Filter("org_id", "EQ", List.of("1")))), true));
        assertThrows(BizException.class, () -> BillListChecks.validate(definition(false, false, List.of(new Filter("people.name", "EQ", List.of("姓名")))), true));
        assertThrows(BizException.class, () -> BillListChecks.validate(definition(false, false, List.of(new Filter("amount", "GE", List.of("金额")))), true));
    }

    @Test
    void onlyPublishedQueryKeysMayBeUsed() {
        var fields = new BillListFields(definition(false, false, List.of()));
        var request = new BillListForm();
        request.setSortField("col:sum");
        request.setSortOrder("desc");
        assertDoesNotThrow(() -> BillListFilters.requested(fields, request));
        request.setSortField("amount");
        assertThrows(BizException.class, () -> BillListFilters.requested(fields, request));
        request.setSortField(null);
        request.setFilters("""
                [{"field":"col:title","operator":"EQ","value":"请假"}]
                """);
        assertThrows(BizException.class, () -> BillListFilters.requested(fields, request));
    }
}
