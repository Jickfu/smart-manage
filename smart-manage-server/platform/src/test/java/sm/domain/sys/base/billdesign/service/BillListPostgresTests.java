package sm.domain.sys.base.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.billdesign.model.form.BillListForm;
import sm.domain.sys.base.billdesign.model.form.BillListView.Filter;
import sm.domain.sys.base.billdesign.model.form.BillSaveForm;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sm.domain.sys.base.billdesign.service.BillListTests.definition;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillListPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private final BillTableStore store = new BillTableStore(database.jdbc);

    private BillSaveForm create(String title, String train, String flight) {
        return new BillSaveForm(BillListTests.KEY, 1, 1L, null, null, LocalDate.of(2026, 1, 1),
                Map.of("subject", title, "labels", List.of("B", "A"), "people", List.of("100", "200")),
                Map.of("cost", List.of(new BillSaveForm.Row(null, Map.of("description", "火车", "amount", train)),
                        new BillSaveForm.Row(null, Map.of("description", "飞机", "amount", flight)))));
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
