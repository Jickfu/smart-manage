package sm.system.excel;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExcelWorkbookServiceTests {
    private final ExcelWorkbookService service = new ExcelWorkbookService();

    @Test
    void shouldRoundTripDynamicWorkbook() {
        byte[] content = service.write("用户", List.of("登录账号*", "姓名*"),
                List.of(List.of("zhangsan", "张三")));

        assertThat(service.read(content)).containsExactly(
                new ExcelDataRow(2, java.util.Map.of("登录账号*", "zhangsan", "姓名*", "张三")));
    }

    @Test
    void shouldPreservePhysicalRowNumberAcrossBlankRows() throws Exception {
        byte[] content;
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                var output = new java.io.ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("用户");
            sheet.createRow(0).createCell(0).setCellValue("登录账号*");
            sheet.createRow(1).createCell(0).setCellValue("user001");
            sheet.createRow(3).createCell(0).setCellValue("user002");
            workbook.write(output);
            content = output.toByteArray();
        }

        assertThat(service.read(content)).extracting(ExcelDataRow::rowNumber).containsExactly(2, 4);
    }

    @Test
    void onlyBlankCellsAreAllowedBeyondTheHeader() throws Exception {
        var headers = List.of("账号", "任职");
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                var output = new java.io.ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("用户");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue(headers.getFirst());
            header.createCell(1).setCellValue(headers.getLast());
            header.createCell(9).setCellStyle(workbook.createCellStyle());
            var row = sheet.createRow(3);
            row.createCell(0).setCellValue("user001");
            var extra = row.createCell(9);
            extra.setCellStyle(workbook.createCellStyle());
            workbook.write(output);
            assertThat(service.read(output.toByteArray(), headers).getFirst().values()).containsEntry("任职", "");

            extra.setCellValue("HQ:经理");
            output.reset();
            workbook.write(output);
            assertThatThrownBy(() -> service.read(output.toByteArray(), headers))
                    .isInstanceOf(BizException.class).hasMessageContaining("第 4 行 J 列超出表头范围");
        }
    }

    @Test
    void roundTripTemplatesKeepLeadingSignsAndQuotesInStringCells() throws Exception {
        var values = List.of("-staff", "'-staff", "=1+1", "+2", "@name", "'原始值");
        var headers = List.of("账号", "工号", "姓名", "职位", "组织", "原值");
        byte[] content = service.write("用户", headers, List.of(values));
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(content))) {
            var row = workbook.getSheetAt(0).getRow(1);
            for (int index = 0; index < values.size(); index++) {
                assertThat(row.getCell(index).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.STRING);
            }
        }
        var row = service.read(content, headers).getFirst();
        assertThat(headers.stream().map(header -> row.values().get(header)).toList()).isEqualTo(values);
    }

    @Test
    void shouldEscapeFormulaLikeExportText() {
        assertThat(service.safeText("=1+1")).isEqualTo("'=1+1");
        assertThat(service.safeText("+cmd")).isEqualTo("'+cmd");
        assertThat(service.safeText("normal")).isEqualTo("normal");
    }

    @Test
    void rejectsExternalHyperlinksEvenWithoutWorkbookReferences() throws Exception {
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                var output = new java.io.ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("用户");
            sheet.createRow(0).createCell(0).setCellValue("账号");
            var cell = sheet.createRow(1).createCell(0);
            cell.setCellValue("user001");
            var link = workbook.getCreationHelper().createHyperlink(org.apache.poi.common.usermodel.HyperlinkType.URL);
            link.setAddress("https://example.com/");
            cell.setHyperlink(link);
            assertThat(workbook.getExternalLinksTable()).isEmpty();
            workbook.write(output);
            assertThatThrownBy(() -> service.read(output.toByteArray(), List.of("账号")))
                    .isInstanceOf(BizException.class).hasMessageContaining("不允许包含外部链接");
        }
    }

    @Test
    void rejectsMacroEnabledWorkbookRenamedAsXlsx() throws Exception {
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(org.apache.poi.xssf.usermodel.XSSFWorkbookType.XLSM);
                var output = new java.io.ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("用户");
            sheet.createRow(0).createCell(0).setCellValue("账号");
            sheet.createRow(1).createCell(0).setCellValue("user001");
            workbook.write(output);
            assertThatThrownBy(() -> service.read(output.toByteArray(), List.of("账号")))
                    .isInstanceOf(BizException.class).hasMessageContaining("启用宏");
        }
    }

    @Test
    void shouldRejectFormulaCellsOnImport() throws Exception {
        byte[] content;
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                var output = new java.io.ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("用户");
            sheet.createRow(0).createCell(0).setCellValue("登录账号*");
            sheet.createRow(1).createCell(0).setCellFormula("1+1");
            workbook.write(output);
            content = output.toByteArray();
        }

        assertThatThrownBy(() -> service.read(content)).isInstanceOf(BizException.class)
                .hasMessageContaining("不允许包含公式");
    }

    @Test
    void shouldRejectOutdatedHeaders() {
        byte[] content = service.write("用户", List.of("旧表头"), List.of(List.of("值")));

        assertThatThrownBy(() -> service.read(content, List.of("新表头")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("表头");
    }

    @Test
    void shouldRejectTooManyExportRows() {
        List<List<String>> rows = java.util.stream.IntStream.rangeClosed(1, ExcelWorkbookService.MAX_ROWS + 1)
                .mapToObj(index -> List.of("row-" + index)).toList();

        assertThatThrownBy(() -> service.write("用户", List.of("账号"), rows))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("最大 10000 行");
    }

    @Test
    void shouldRejectTooLongExportCell() {
        String value = "x".repeat(ExcelWorkbookService.MAX_CELL_LENGTH + 1);

        assertThatThrownBy(() -> service.write("用户", List.of("账号"), List.of(List.of(value))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("最大 4000 字符");
    }
}
