package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.form.BillListView.Column;
import sm.domain.sys.development.billdesign.model.form.BillListView.Filter;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static sm.domain.sys.development.billdesign.service.BillListTests.definition;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillListPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private final BillTableStore store = new BillTableStore(database.jdbc, null, null, null);

    private BillSaveForm create(String title, String train, String flight) {
        return create(title, List.of(new BillSaveForm.Row(null, Map.of("description", "火车", "amount", train)),
                new BillSaveForm.Row(null, Map.of("description", "飞机", "amount", flight))));
    }

    private BillSaveForm create(String title, List<BillSaveForm.Row> rows) {
        return new BillSaveForm(BillListTests.KEY, 1, 1L, null, null, LocalDate.of(2026, 1, 1),
                Map.of("subject", title, "labels", List.of("B", "A"), "people", List.of("100", "200")),
                Map.of("cost", rows));
    }

    @Test
    void referencesUseTheCurrentVisibleHeadersWithoutExpandingDetailRows() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var model = definition(true, false, List.of(new Filter("subject", "STARTS_WITH", List.of("出差"))));
            store.install(null, model);
            long otherUser = store.save(model, 1, 3, create("出差甲", List.of()), false);
            long otherOrg = store.save(model, 3, 2, create("出差乙", List.of()), false);
            long hidden = store.save(model, 1, 2, create("其他", List.of()), false);
            long empty = store.save(model, 1, 2, create("出差丙", List.of()), false);
            long multiple = store.save(model, 1, 2, create("出差%_丁", "3", "4"), false);
            var reader = mock(BillRuntimeReader.class);
            when(reader.access(BillListTests.KEY, null, "reference"))
                    .thenReturn(new BillRuntimeReader.Access(model, 2, 2, 1, List.of("listPage", "detail"), BillFieldAccess.UNRESTRICTED));
            var references = new BillObjectReferences(new CodeBillCatalog(List.of()), null, reader, database.jdbc, null);
            // 已绑定版本 1 的引用在目标发布版本 2 后仍按稳定标识查值。
            var ref = new BillObjectRef(BillListTests.KEY, 1, "subject", List.of(
                    new BillObjectRef.Property("field:subject", "主题", "TEXT"),
                    new BillObjectRef.Property("bizDate", "日期", "DATE"),
                    new BillObjectRef.Property("billStatus", "状态", "TEXT")));
            var ids = List.of(empty, multiple, otherOrg, otherUser, hidden);
            var first = references.page(ref, new BillReferenceQuery(1, 1, "", ids, null, null, null));
            var second = references.page(ref, new BillReferenceQuery(2, 1, "", ids, null, null, null));
            assertEquals(2, first.total());
            assertEquals(2, second.total());
            assertNotEquals(first.records().getFirst().id(), second.records().getFirst().id());
            var byName = references.page(ref, new BillReferenceQuery(1, 20, "%_", null, "bizDate", "PREFIX", "2026-01"));
            assertEquals(1, byName.total());
            var selected = byName.records().getFirst();
            assertEquals(multiple, selected.id());
            assertEquals("出差%_丁", selected.name());
            assertEquals(Map.of("field:subject", "出差%_丁", "bizDate", "2026-01-01", "billStatus", "A"), selected.properties());
            var batch = references.page(ref, new BillReferenceQuery(1, 20, null, ids, "field:subject", "CONTAINS", "%_"));
            assertEquals(byName, batch);
            // 状态物理列是定长字符，比较时也必须遵守引用契约的完整文本匹配。
            assertEquals(0, references.page(ref, new BillReferenceQuery(1, 20, "", null, "billStatus", "EQ", "A ")).total());
            assertEquals(0, references.page(ref, new BillReferenceQuery(1, 20, "", List.of(), null, null, null)).total());
        });
    }

    @Test
    void listReferenceOptionsIntersectSourceAndTargetVisibilityBeforePaging() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var target = definition(true, false, List.of(new Filter("subject", "STARTS_WITH", List.of("出差"))));
            store.install(null, target);
            long selected = store.save(target, 1, 2, create("出差甲", "1", "2"), false);
            long notUsed = store.save(target, 1, 2, create("出差乙", List.of()), false);
            long excluded = store.save(target, 1, 2, create("其他", List.of()), false);
            var ref = new BillObjectRef(BillListTests.KEY, 1, null, List.of());
            var field = new Field("requests", "requests", "申请", "MULTI_REFERENCE", "requests", false, null, null, null, null, null, "BILL", null, ref);
            var head = new Section("header", "head", "单头", BillListTests.TABLE + "_claims", List.of(field));
            var view = new BillListView(List.of(), List.of(), "CONTAINS", List.of("requests"), List.of(), List.of(), List.of(), null, null, null, false);
            var source = new BillDefinitionForm("verify.office.claim", "报销", List.of(head), null, List.of(), List.of("save"), List.of(), view);
            store.install(null, source);
            var date = LocalDate.of(2026, 1, 1);
            var row = new BillSaveForm(source.objectKey(), 1, 1L, null, null, date,
                    Map.of("requests", List.of(Long.toString(selected), Long.toString(excluded))), Map.of());
            store.save(source, 1, 2, row, false);
            store.save(source, 1, 2, row, false);
            store.save(source, 1, 3, new BillSaveForm(source.objectKey(), 1, 1L, null, null, date,
                    Map.of("requests", List.of(Long.toString(notUsed))), Map.of()), false);
            var reader = mock(BillRuntimeReader.class);
            when(reader.access(BillListTests.KEY, null, "reference"))
                    .thenReturn(new BillRuntimeReader.Access(target, 1, 2, 1, List.of("listPage", "detail"), BillFieldAccess.UNRESTRICTED));
            var references = new BillReferences(database.jdbc, new BillObjectReferences(new CodeBillCatalog(List.of()), null, reader, database.jdbc, null));
            var form = new BillReferenceForm();
            form.setFieldId("requests");
            form.setScope("LIST");
            form.setPageSize(1);
            var page = references.options(source, form, 1, 2);
            assertEquals(1, page.getTotal());
            assertEquals(selected, page.getRecords().getFirst().id());
            form.setIds(List.of(excluded, notUsed));
            assertEquals(0, references.options(source, form, 1, 2).getTotal());
            form.setIds(null);
            form.setScope(null);
            assertEquals(2, references.options(source, form, 1, 2).getTotal());
        });
    }

    @Test
    void propertyConditionsUseAuthorizedTargetsBeforePagingAndExport() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var target = definition(true, false, List.of(new Filter("subject", "STARTS_WITH", List.of("出差"))));
            store.install(null, target);
            long first = store.save(target, 1, 2, create("出差杭州", "1", "2"), false);
            long second = store.save(target, 1, 2, create("出差杭州二期", List.of()), false);
            long excluded = store.save(target, 1, 2, create("探亲杭州", List.of()), false);
            long denied = store.save(target, 1, 3, create("出差杭州三期", List.of()), false);
            var ref = new BillObjectRef(BillListTests.KEY, 1, null, List.of(new BillObjectRef.Property("field:subject", "主题", "TEXT")));
            var source = claims(ref, "request.field:subject", List.of(new Filter("request.field:subject", "NOT_CONTAINS", List.of("上海"))));
            store.install(null, source);
            var claims = saveClaims(source, first, second, excluded, denied);
            var reader = mock(BillRuntimeReader.class);
            when(reader.access(BillListTests.KEY, null, "reference"))
                    .thenReturn(new BillRuntimeReader.Access(target, 1, 2, 1, List.of("listPage", "detail"), BillFieldAccess.UNRESTRICTED));
            var objects = new BillObjectReferences(new CodeBillCatalog(List.of()), null, reader, database.jdbc, null);
            var form = new BillListForm();
            form.setPageNum(2);
            form.setPageSize(1);
            form.setKeyword("杭州");
            form.setFilters("""
                    [{"field":"col:property","operator":"STARTS_WITH","value":"出差"}]
                    """);
            var page = objects.listQuery(source).page(database.jdbc, 1, 2, form, null);
            assertEquals(2, page.getTotal());
            assertEquals(claims.getFirst(), page.getRecords().getFirst().id());
            assertEquals(List.of(claims.get(1), claims.getFirst()), objects.listQuery(source).exportIds(database.jdbc, 1, 2, form, null, null, 10));
            when(reader.access(BillListTests.KEY, null, "reference"))
                    .thenReturn(new BillRuntimeReader.Access(target, 1, 2, 1, List.of("listPage", "detail"), new BillFieldAccess(Set.of("subject"), Set.of())));
            assertThrows(BizException.class, () -> objects.listQuery(source).page(database.jdbc, 1, 2, new BillListForm(), null));
        });
    }

    @Test
    void detailPropertyMatchesTheSameRowAndHeaderFiltersOnlyTheProjectedValue() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var target = definition(true, false, List.of());
            store.install(null, target);
            long first = store.save(target, 1, 2, create("上海", List.of()), false);
            long second = store.save(target, 1, 2, create("杭州", "1", "2"), false);
            var reader = mock(BillRuntimeReader.class);
            when(reader.access(BillListTests.KEY, null, "reference"))
                    .thenReturn(new BillRuntimeReader.Access(target, 1, 2, 1, List.of("listPage", "detail"), BillFieldAccess.UNRESTRICTED));
            var objects = new BillObjectReferences(new CodeBillCatalog(List.of()), null, reader, database.jdbc, null);
            var tables = new BillTableStore(database.jdbc, null, null, objects);
            var source = detailClaims(false, false);
            tables.install(null, source);
            var lines = List.of(new BillSaveForm.Row(null, Map.of("request", Long.toString(first), "amount", "10")),
                    new BillSaveForm.Row(null, Map.of("request", Long.toString(second), "amount", "20")),
                    new BillSaveForm.Row(null, Map.of("request", Long.toString(second), "amount", "30")));
            long id = tables.save(source, 1, 2, new BillSaveForm(source.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 1, 1),
                    Map.of("subject", "报销"), Map.of("cost", lines)), false);
            var form = new BillListForm();
            form.setFilters("""
                    [{"field":"amount","operator":"EQ","value":"10"}]
                    """);
            // 固定条件是杭州，金额 10 属于另一行，不能分别命中。
            assertEquals(0, tables.listPage(source, 1, 2, form).getTotal());
            assertEquals(1, tables.listPage(detailClaims(false, true), 1, 2, form).getTotal());
            form.setFilters("""
                    [{"field":"col:project","operator":"EQ","value":"杭州"}]
                    """);
            // 单头投影展示第一行的上海，展开后两行杭州都可见，但导出和跨单计数仍按整单去重。
            assertEquals(0, tables.listPage(source, 1, 2, form).getTotal());
            var expanded = detailClaims(true, false);
            form.setPageNum(2);
            form.setPageSize(1);
            var page = tables.listPage(expanded, 1, 2, form);
            assertEquals(2, page.getTotal());
            assertEquals("30.00", page.getRecords().getFirst().entries().get("cost").getFirst().values().get("amount"));
            assertEquals(List.of(id), objects.listQuery(expanded).exportIds(database.jdbc, 1, 2, form, null, null, 1));
            assertEquals(1, tables.query(expanded, 1, 2, new BillQuery(1, 1, null)).total());
        });
    }

    private BillDefinitionForm detailClaims(boolean expanded, boolean separateRows) {
        var ref = new BillObjectRef(BillListTests.KEY, 1, null, List.of(new BillObjectRef.Property("field:subject", "主题", "TEXT")));
        var path = "request.field:subject";
        var header = new Section("header", "head", "单头", BillListTests.TABLE + "_claims", List.of(
                new Field("subject", "subject", "主题", "TEXT", "subject", false, 100, null, null, null, null, null, null, null)));
        var line = new Section("lines", "cost", "费用", BillListTests.TABLE + "_lines", List.of(
                new Field("request", "request", "申请", "REFERENCE", "request", false, null, null, null, null, null, "BILL", null, ref),
                new Field("amount", "amount", "金额", "DECIMAL", "amount", false, null, 16, 2, null, null, null, null, null)));
        var columns = List.of(new Column("project", path, null, null, null, null, null, null, false, false, true, false),
                new Column("amount", "amount", null, null, null, null, null, null, false, false, false, false));
        var view = new BillListView(columns, List.of(), null, List.of("amount"), List.of(), List.of(new Filter(path, "EQ", List.of("杭州"))),
                List.of(), expanded ? "lines" : null, null, null, separateRows);
        var source = new BillDefinitionForm("verify.office.claim", "报销", List.of(header, line), null, List.of(), List.of("save"), List.of(), view);
        BillListChecks.validate(source, true);
        return source;
    }

    private BillDefinitionForm claims(BillObjectRef ref, String path, List<Filter> fixed) {
        var field = new Field("request", "request", "申请", "REFERENCE", "request", false, null, null, null, null, null, "BILL", null, ref);
        var head = new Section("header", "head", "单头", BillListTests.TABLE + "_claims", List.of(field));
        var column = new Column("property", path, null, null, null, null, null, null, true, false, true, false);
        var quick = "TEXT".equals(ref.properties().getFirst().type()) ? path : "request.name";
        var view = new BillListView(List.of(column), List.of(quick), "CONTAINS", List.of(path), List.of(), fixed, List.of(), null, null, null, false);
        var source = new BillDefinitionForm("verify.office.claim", "报销", List.of(head), null, List.of(), List.of("save"), List.of(), view);
        BillListChecks.validate(source, true);
        assertTrue(BillListFields.usesPropertyFilters(source));
        return source;
    }

    private List<Long> saveClaims(BillDefinitionForm source, Long... ids) {
        return List.of(ids).stream().map(id -> store.save(source, 1, 2, new BillSaveForm(source.objectKey(), 1, 1L, null, null, LocalDate.of(2026, 1, 1),
                Map.of("request", id.toString()), Map.of()), false)).toList();
    }

    @Test
    void codeProviderDateTimeKeepsFractionalEndSecondAndNeverUsesAnIncompletePage() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var ref = new BillObjectRef("demo.office.leave", 2, "reason", List.of(new BillObjectRef.Property("field:endTime", "请假结束时间", "DATETIME")));
            var source = claims(ref, "request.field:endTime", List.of());
            store.install(null, source);
            var saved = saveClaims(source, 101L, 102L, 103L);
            var objects = mock(BillObjectReferences.class);
            when(objects.codeObject(ref)).thenReturn(true);
            var items = List.of(new BillReferencePage.Item(101, "LV-A", "事假", Map.of("field:endTime", "2031-02-04T12:10:15.123400")),
                    new BillReferencePage.Item(102, "LV-B", "年假", Map.of("field:endTime", "2031-02-04T12:10:16")));
            when(objects.page(ref, new BillReferenceQuery(1, 1000, null, null, null, null, null), null, null, BillReferenceQuery.Purpose.HISTORY))
                    .thenReturn(new BillReferencePage(2, items)).thenReturn(new BillReferencePage(1001, items));
            var form = new BillListForm();
            form.setPageSize(10);
            form.setPageNum(1);
            form.setFilters("""
                    [{"field":"request.field:endTime","operator":"BETWEEN","values":["2031-02-04 09:00:00","2031-02-04 12:10:15"]}]
                    """);
            var tables = new BillTableStore(database.jdbc, null, null, objects);
            var page = tables.listPage(source, 1, 2, form);
            assertEquals(1, page.getTotal());
            assertEquals(saved.getFirst(), page.getRecords().getFirst().id());
            assertThrows(BizException.class, () -> tables.listPage(source, 1, 2, form));
        });
    }

    @Test
    void keepsEmptyDraftInDetailPageButOnlyRealRowsCanMatchDetailFilters() {
        assertTrue(database.jdbc.queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var model = definition(true, false, List.of(new Filter("subject", "STARTS_WITH", List.of("出差"))));
            store.install(null, model);
            var draft = create("出差", List.of());
            store.save(model, 1, 3, draft, false);
            store.save(model, 3, 2, draft, false);
            long excludedId = store.save(model, 1, 2, create("其他", List.of()), false);
            long emptyId = store.save(model, 1, 2, draft, false);
            long singleId = store.save(model, 1, 2, create("出差甲", List.of(new BillSaveForm.Row(null, Map.of("description", "", "amount", "4")))), false);
            long multipleId = store.save(model, 1, 2, create("出差乙", "2", "3"), false);

            // 同一批单据的页面展开为四行，对象查询仍按三张单据计数和分页。
            var summary = store.query(model, 1, 2, new BillQuery(2, 1, null));
            assertEquals(3, summary.total());
            assertEquals(singleId, summary.records().getFirst().id());
            assertEquals(emptyId, store.query(model, 1, 2, new BillQuery(3, 1, null)).records().getFirst().id());
            String number = Long.toString(multipleId);
            var exact = store.query(model, 1, 2, new BillQuery(1, 10, number));
            assertEquals(1, exact.total());
            assertEquals(multipleId, exact.records().getFirst().id());
            assertEquals(0, store.query(model, 1, 2, new BillQuery(1, 10, number.substring(1))).total());
            assertEquals(0, store.query(model, 1, 2, new BillQuery(1, 10, Long.toString(excludedId))).total());

            var form = new BillListForm();
            form.setPageSize(1);
            form.setPageNum(4);
            var page = store.listPage(model, 1, 2, form);
            assertEquals(4, page.getTotal());
            var emptyRow = page.getRecords().getFirst();
            assertEquals(emptyId, emptyRow.id());
            assertEquals(List.of(), emptyRow.entries().get("cost"));
            assertEquals("出差", emptyRow.values().get("subject"));
            form.setPageNum(1);
            form.setKeyword(Long.toString(emptyId));
            assertEquals(emptyId, store.listPage(model, 1, 2, form).getRecords().getFirst().id());
            assertEquals(List.of(), store.detail(model, 1, 2, emptyId).entries().get("cost"));
            form.setKeyword(null);
            var fixed = definition(true, false, List.of(new Filter("description", "EMPTY", List.of())));
            assertEquals(1, store.listPage(fixed, 1, 2, form).getTotal());
            form.setFilters("""
                    [{"field":"description","operator":"EMPTY"}]
                    """);
            var filtered = store.listPage(model, 1, 2, form);
            assertEquals(1, filtered.getTotal());
            assertEquals(singleId, filtered.getRecords().getFirst().id());
        });
    }

    @Test
    void appliesScopeFixedFiltersDetailPredicatesAggregatesAndStableOrdering() {
        assertTrue(database.jdbc.queryForObject("SELECT current_database()", String.class).startsWith("smart_manage_verify_"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var fixed = List.of(new Filter("subject", "STARTS_WITH", List.of("出差")));
            var model = definition(false, false, fixed);
            store.install(null, model);
            store.save(model, 1, 2, create("其他", "16", "99"), false);
            store.save(model, 1, 3, create("出差", "16", "99"), false);
            store.save(model, 3, 2, create("出差", "16", "99"), false);
            store.save(model, 1, 2, create("出差甲", "3.30", "9.10"), false);
            long latest = store.save(model, 1, 2, create("出差乙", "3.30", "9.10"), false);
            var form = new BillListForm();
            form.setKeyword("火车");
            form.setPageSize(1);
            form.setFilters("""
                    [{"field":"all:people","operator":"IN","values":["100","200"]},
                     {"field":"labels","operator":"IN","values":["A"]},
                     {"field":"col:sum","operator":"GE","value":"12.40"}]
                    """);
            var page = store.listPage(model, 1, 2, form);
            assertEquals(2, page.getTotal());
            var first = page.getRecords().getFirst();
            assertEquals(latest, first.id());
            assertEquals(List.of("100", "200"), first.values().get("people"));
            assertEquals(List.of("B", "A"), first.values().get("labels"));
            assertEquals("12.40", first.entries().get("cost").getFirst().values().get("amount"));
            form.setPageNum(2);
            assertNotEquals(latest, store.listPage(model, 1, 2, form).getRecords().getFirst().id());
            form.setPageNum(1);
            form.setFilters("""
                    [{"field":"description","operator":"EQ","value":"火车"},
                     {"field":"labels","operator":"IN","values":["B"]},
                     {"field":"amount","operator":"GT","value":"8"}]
                    """);
            assertEquals(0, store.listPage(model, 1, 2, form).getTotal());
            assertEquals(2, store.listPage(definition(false, true, fixed), 1, 2, form).getTotal());
            form.setKeyword(null);
            form.setFilters(null);
            form.setSortField("col:sum");
            form.setSortOrder("ASC");
            var detailPage = store.listPage(definition(true, false, fixed), 1, 2, form);
            assertEquals(4, detailPage.getTotal());
            var detail = detailPage.getRecords().getFirst().entries().get("cost").getFirst();
            assertEquals("3.30", detail.values().get("amount"));
            assertTrue(detail.id() > 0);
        });
    }
}
