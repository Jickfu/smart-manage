package sm.domain.sys.development.report.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.billconversion.contract.ConversionStatistics.Allocation;
import sm.domain.sys.development.billconversion.contract.ConversionStatistics.Source;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.LineReport;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportLinesTests {
    private static final LocalDate DATE = LocalDate.of(2026, 1, 8);

    private static BillDescriptor.Field field(String id, String type) {
        return new BillDescriptor.Field(id, id, id, type, null, null, List.of(), false, false, null, 18, 6, null);
    }

    private static BillDescriptor descriptor() {
        var main = new BillDescriptor.Entry("items", "items", "物料", List.of(field("unit", "TEXT"), field("quantity", "DECIMAL"), field("price", "DECIMAL")));
        var plans = new BillDescriptor.Entry("plans", "plans", "交货计划", List.of(field("planned", "DECIMAL")), "items", "quantity", "planned");
        return new BillDescriptor("demo.procurement.order", "订单", 1, "METADATA", List.of(), List.of(main, plans), List.of(BillDescriptor.Operation.READ));
    }

    private static BillDocument bill(String unit, long id) {
        var main = new BillDocument.Row(10, new BillDocument.Data(Map.of("unit", unit, "quantity", "11.000000"), Map.of()));
        var first = new BillDocument.Row(11, new BillDocument.Data(Map.of("planned", "7.000000"), Map.of()), 10L);
        var next = new BillDocument.Row(12, new BillDocument.Data(Map.of("planned", "4.000000"), Map.of()), 10L);
        return new BillDocument(new BillPage.Item(id, 1, "PO" + id, DATE, "B"), new BillDocument.Data(Map.of(), Map.of()), Map.of("items", List.of(main), "plans", List.of(first, next)));
    }

    private static ReportDefinition model(List<String> columns) {
        var lines = new LineReport("PROGRESS", "items", columns, "unit", "to_receipt", "plans", "planned", null, false, true);
        return new ReportDefinition("demo.procurement.execution", "执行查询", "demo.procurement.order", 1, "quantity", "DECIMAL", 6, null, "STATUS", List.of(), "YEAR", lines);
    }

    @Test
    void draftReservesQuantityWithoutBecomingEffectiveAndUnitsDoNotMix() {
        var report = model(List.of("unit", "quantity"));
        ReportLines.validate(report, descriptor());
        var seven = new BigDecimal("7.000000");
        var two = new BigDecimal("2.000000");
        var allocations = List.of(new Allocation(new Source(100, 11), 1, 201L, "IN01", seven, seven, seven, null),
                new Allocation(new Source(100, 12), 2, 202L, "IN02", two, two, BigDecimal.ZERO, null));
        var result = ReportLines.assemble(report, 1, new BillStatistics.Filter(DATE, DATE, null), new ReportForms.Query(report.reportKey(), DATE, DATE, null),
                descriptor(), List.of(bill("件", 100), bill("台", 101)), allocations);
        assertThat(result.summary().count()).isEqualTo(2);
        assertThat(result.summary().total()).isNull();
        assertThat(result.table().subtotals()).hasSize(2);
        assertThat(result.table().rows().getFirst().cells()).containsEntry("$occupied", "9.000000").containsEntry("$effective", "7.000000")
                .containsEntry("$pending", "4.000000").containsEntry("$available", "2.000000");
        assertThat(result.table().rows().getLast().cells()).containsEntry("$pending", "11.000000").containsEntry("$available", "11.000000");
    }

    @Test
    void combinesVisibleColumnFiltersBeforeTotals() {
        var report = model(List.of("unit", "quantity"));
        var query = new ReportForms.Query(report.reportKey(), DATE, DATE, null, null, null, Map.of("unit", "台", "quantity", "11"));
        var result = ReportLines.assemble(report, 1, new BillStatistics.Filter(DATE, DATE, null), query, descriptor(), List.of(bill("件", 100), bill("台", 101)), List.of());
        assertThat(result.summary().count()).isOne();
        assertThat(result.summary().total()).isEqualTo("11.000000");
        assertThat(result.table().subtotals()).singleElement().satisfies(total -> assertThat(total.unit()).isEqualTo("台"));
    }

    @Test
    void parentPriceCannotBeUsedToSubtractChildQuantities() {
        var valid = model(List.of("unit", "quantity", "price"));
        var broken = new ReportDefinition(valid.reportKey(), valid.name(), valid.objectKey(), 1, "price", "DECIMAL", 6, null, "STATUS", List.of(), "YEAR", valid.lines());
        assertThatThrownBy(() -> ReportChecks.bind(broken, descriptor())).isInstanceOf(BizException.class).hasMessageContaining("计量关系");
    }

    @Test
    void childMeasureIsNotAnOrdinaryColumnOfParentRow() {
        assertThatThrownBy(() -> ReportLines.validate(model(List.of("unit", "quantity", "planned")), descriptor())).isInstanceOf(BizException.class).hasMessageContaining("跨分录");
    }
}
