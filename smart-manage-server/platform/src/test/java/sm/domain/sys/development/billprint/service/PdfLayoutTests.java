package sm.domain.sys.development.billprint.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.report.contract.ReportTable;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PdfLayoutTests {
    private static final PrintTemplate TEMPLATE = new PrintTemplate("demo.procurement.order_print", "采购订单", "demo.procurement.purchase_order", 1,
            "BILL", true, true, "A4", false, 12, 10, 24, "采购订单", "收货人签字", "", true, true, false, true, true, List.of(), null, List.of(), null, List.of(), java.util.Map.of());

    @Test
    void embedsChineseFontRepeatsHeadersAndStartsAnotherBill() throws Exception {
        var path = System.getProperty("sm.print.testFont", "C:/Windows/Fonts/NotoSansSC-VF.ttf");
        assumeTrue(Files.isRegularFile(Path.of(path)));
        var pdf = new PdfLayout(new MockEnvironment().withProperty(PdfLayout.PROPERTY, path));
        var rows = new ArrayList<PrintDocument.Line>();
        for (int index = 1; index <= 45; index++) {
            rows.add(new PrintDocument.Line(List.of("物料编号 " + index, "11.000000"), List.of("采购物料", "数量"), false, false, index == 45, 0, "件", "数量", "11.000000"));
        }
        rows.add(new PrintDocument.Line(List.of("计划一     7", "计划二     4"), List.of("交货日期", "计划数量"), false, false, false, 16));
        rows.add(new PrintDocument.Line(List.of("乙供应商", "4.000000"), List.of("采购物料", "数量"), false, true, false, 0));
        try (var result = Loader.loadPDF(pdf.render(new PrintDocument(TEMPLATE, rows)))) {
            assertThat(result.getNumberOfPages()).isEqualTo(3);
            var text = new PDFTextStripper();
            // 部分字体将汉字和部首映射到同一字形，提取器会返回兼容部首编码。
            var contents = java.text.Normalizer.normalize(text.getText(result), java.text.Normalizer.Form.NFKC);
            assertThat(contents).contains("乙供应商", "计划一", "计划二", "11.000000", "第 3 ").containsPattern("第 3 [页⻚]");
            assertThat(contents.split("采购物料")).hasSize(4);
            assertThat(contents.split("本[页⻚]小计")).hasSize(3);
            var resources = result.getPage(0).getResources();
            assertThat(resources.getFont(resources.getFontNames().iterator().next()).isEmbedded()).isTrue();
        }
        var overflow = new PrintDocument.Line(List.of("超长文本".repeat(4000)), List.of(), false, false, false, 0);
        assertThatThrownBy(() -> pdf.render(new PrintDocument(TEMPLATE, List.of(overflow)))).isInstanceOf(BizException.class).hasMessageContaining("单行");
    }

    @Test
    void absentConfiguredFontDoesNotProduceUnreadablePdf() {
        var pdf = new PdfLayout(new MockEnvironment().withProperty(PdfLayout.PROPERTY, "missing-print-font.ttf"));
        assertThatThrownBy(pdf::font).isInstanceOf(BizException.class).hasMessageContaining("中文 TTF");
    }

    @Test
    void outputUsesStatusNamesWithoutFillingEmptySubtotalCells() {
        var table = new ReportTable(List.of(new ReportTable.Column("$status", "状态", false)), List.of(), List.of());
        assertThat(PrintDocument.values(table, Map.of("$status", "C"))).containsExactly("已审核");
        assertThat(PrintDocument.values(table, Map.of())).containsExactly("");
    }
}
