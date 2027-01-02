package sm.domain.sys.development.billexchange.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelDataRow;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExchangeTemplateTests {
    private static final BillDescriptor.Field REASON = field("reason", "TEXT", true);
    private static final BillDescriptor.Field AMOUNT = field("amount", "DECIMAL", false);

    private static BillDescriptor.Field field(String key, String type, boolean required) {
        return new BillDescriptor.Field(key + "Id", key, key, type, null, null, List.of(), true, required, null, 8, 2, null);
    }

    private BillExchangeGateway.Session session(BillFieldAccess access) {
        var session = mock(BillExchangeGateway.Session.class);
        var model = new BillDescriptor("sys.base.request", "申请", 1, "METADATA", List.of(REASON, AMOUNT), List.of(), List.of());
        when(session.definition()).thenReturn(model);
        when(session.fields()).thenReturn(access);
        return session;
    }

    @Test
    void serverFiltersColumnsBeforeAcceptingCustomTitlesAndOrder() {
        var session = session(new BillFieldAccess(Set.of(), Set.of(AMOUNT.id())));
        var template = new ExchangeTemplate(session, DataExportLayout.IMPORT_TEMPLATE);
        var reason = new BillExchangeForm.Column("head.reason", "申请目的");
        var amount = new BillExchangeForm.Column("head.amount", "经费");
        var date = new BillExchangeForm.Column("bizDate", "日期");
        assertThat(template.select(List.of(reason, date))).extracting(ExchangeTemplate.Binding::title).containsExactly("申请目的", "日期");
        assertThatThrownBy(() -> template.select(List.of(reason, date, amount))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> template.select(List.of(date))).hasMessageContaining("必需列");
        assertThatThrownBy(() -> template.select(List.of(reason, new BillExchangeForm.Column("bizDate", " 申请目的")))).hasMessageContaining("列标题");
        assertThat(new ExchangeTemplate(session, DataExportLayout.EXPORT_TEMPLATE).select(List.of(amount))).hasSize(1);
        var hidden = session(new BillFieldAccess(Set.of(AMOUNT.id()), Set.of()));
        var denied = new ExchangeTemplate(hidden, DataExportLayout.EXPORT_TEMPLATE);
        assertThatThrownBy(() -> denied.select(List.of(amount))).hasMessageContaining("不可用");
    }

    @Test
    void decimalAndEnumErrorsReportTheOriginalRowWithoutWriting() {
        var service = session(BillFieldAccess.UNRESTRICTED);
        var columns = new ExchangeTemplate(service, DataExportLayout.IMPORT_TEMPLATE).select(null);
        var row = new ExcelDataRow(9, Map.of("业务日期", "2030-05-10", "reason", "差旅", "amount", "1.012"));
        var result = new ExchangeImport(service, 1, columns, false).execute(List.of(row), true);
        assertThat(result.errors()).singleElement().asString().contains("9", "amount", "数值精度");
        var choice = new BillDescriptor.Field("kind", "kind", "类别", "ENUM", null, null,
                List.of(new BillDescriptor.Choice("OFF", "停用", true), new BillDescriptor.Choice("ON", "启用", false)), true, false, null, null, null, null);
        assertThatThrownBy(() -> ExchangeCells.input(choice, "OFF", Map.of())).isInstanceOf(BizException.class);
        assertThat(ExchangeCells.input(choice, "ON", Map.of())).isEqualTo("ON");
    }

    @Test
    void dateTimeSpreadsheetValuesRoundTripWithoutOffsetsOrPrecisionLoss() {
        var time = field("reportedAt", "DATETIME", true);
        var data = new BillDocument.Data(Map.of("reportedAt", "2030-05-01 09:00:00"), Map.of());
        var codeValue = new BillDocument.Data(Map.of("reportedAt", "2030-05-01T23:59:59.000431"), Map.of());
        var workbooks = new ExcelWorkbookService();
        var headers = List.of("报修时间");
        var content = workbooks.write("设备报修单", headers, List.of(List.of(ExchangeCells.output(time, data)), List.of(ExchangeCells.output(time, codeValue))));
        var cells = workbooks.read(content, headers).stream().map(row -> row.values().get("报修时间")).toList();
        assertThat(cells).containsExactly("2030-05-01 09:00:00", "2030-05-01 23:59:59.000431");
        assertThat(ExchangeCells.input(time, cells.getFirst(), Map.of())).isEqualTo("2030-05-01T09:00");
        assertThat(ExchangeCells.input(time, cells.getLast(), Map.of())).isEqualTo("2030-05-01T23:59:59.000431");
        assertThatThrownBy(() -> ExchangeCells.input(time, "2030-05-01 09:00:00+08:00", Map.of())).isInstanceOf(BizException.class);
    }

    @Test
    void orderedReferencesUseBusinessNumbersAndEscapeSeparators() {
        var reference = new BillDescriptor.Field("project", "project", "项目", "MULTI_REFERENCE", null, "BILL", List.of(), true, false, null, null, null, null);
        var first = new BillDocument.Reference(101L, "A|B", "一");
        var second = new BillDocument.Reference(102L, "C\\D", "二");
        var data = new BillDocument.Data(Map.of("project", List.of("101", "102")), Map.of("project", List.of(first, second)));
        var text = ExchangeCells.output(reference, data);
        assertThat(text).isEqualTo("A\\|B|C\\\\D");
        assertThat(ExchangeCells.input(reference, text, Map.of("A|B", "300", "C\\D", "909"))).isEqualTo(List.of("300", "909"));
        assertThatThrownBy(() -> ExchangeCells.input(reference, "101|102", Map.of())).hasMessageContaining("引用编码");
        assertThatThrownBy(() -> ExchangeCells.codes(reference, "A|A")).hasMessageContaining("重复");
    }
}
