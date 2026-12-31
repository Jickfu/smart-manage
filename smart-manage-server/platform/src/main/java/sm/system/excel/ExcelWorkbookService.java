package sm.system.excel;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.apache.fesod.sheet.FesodSheet;
import org.apache.fesod.sheet.context.AnalysisContext;
import org.apache.fesod.sheet.read.listener.ReadListener;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 隔离 Apache Fesod 的最小 Excel 技术边界，领域模型不引用第三方注解或类型。 */
@Component
public class ExcelWorkbookService {
    public static final int MAX_ROWS = 10_000;
    public static final int MAX_COLUMNS = 64;
    public static final int MAX_CELL_LENGTH = 4_000;
    public static final int MAX_OUTPUT_BYTES = 20 * 1024 * 1024;

    /** 各导入入口统一限制上传格式与文件大小。工作簿内部结构再由 read 核验。 */
    public static byte[] readUpload(MultipartFile file) {
        String name = file == null ? null : file.getOriginalFilename();
        if (name == null || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")) {
            throw new BizException(ResultEnum.PARAM_ERROR, "只支持 .xlsx 文件");
        }
        if (file.getSize() <= 0 || file.getSize() > 20L * 1024 * 1024) {
            throw new BizException(ResultEnum.PARAM_ERROR, "导入文件必须在 20MB 以内");
        }
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "读取导入文件失败", exception);
        }
    }

    public byte[] write(String sheetName, List<String> headers, List<? extends List<?>> rows) {
        validateWriteInput(headers, rows);
        List<List<String>> head = headers.stream().map(List::of).toList();
        ByteArrayOutputStream outputStream = new LimitedByteArrayOutputStream(MAX_OUTPUT_BYTES);
        FesodSheet.write(outputStream).head(head).sheet(sheetName).doWrite(rows);
        return outputStream.toByteArray();
    }

    private void validateWriteInput(List<String> headers, List<? extends List<?>> rows) {
        if (rows.size() > MAX_ROWS) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 导出超过最大 10000 行");
        }
        if (headers.isEmpty() || headers.size() > MAX_COLUMNS) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 导出列数必须在 1～64 列之间");
        }
        for (String header : headers) {
            validateCellLength(header);
        }
        for (List<?> row : rows) {
            if (row.size() > MAX_COLUMNS || row.size() > headers.size()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Excel 导出超过最大 64 列或表头范围");
            }
            for (Object value : row) {
                if (value instanceof CharSequence text) {
                    validateCellLength(text.toString());
                }
            }
        }
    }

    private void validateCellLength(String value) {
        if (value != null && value.length() > MAX_CELL_LENGTH) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 导出单元格超过最大 4000 字符");
        }
    }

    public List<ExcelDataRow> read(byte[] content) {
        return read(content, List.of());
    }

    public List<ExcelDataRow> read(byte[] content, List<String> expectedHeaders) {
        validateSafeWorkbook(content);
        List<RawExcelRow> rawRows = new ArrayList<>();
        FesodSheet.read(new ByteArrayInputStream(content), new ReadListener<Map<Integer, String>>() {
            @Override
            public void invoke(Map<Integer, String> row, AnalysisContext context) {
                // rawRows 包含表头，因此允许 10000 个数据行再加 1 个表头行。
                if (rawRows.size() >= MAX_ROWS + 1) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "Excel 超过最大 10000 行");
                }
                rawRows.add(new RawExcelRow(context.readRowHolder().getRowIndex() + 1,
                        new LinkedHashMap<>(row)));
            }

            @Override
            public void doAfterAllAnalysed(AnalysisContext context) {
            }
        }).headRowNumber(0).sheet(0).doRead();
        if (rawRows.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 数据为空");
        }
        Map<Integer, String> header = rawRows.removeFirst().values();
        if (header.size() > MAX_COLUMNS) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 超过最大 64 列");
        }
        // 带样式的空列没有业务含义；模板按实际列号匹配，防止缺列或整体错位。
        header.values().removeIf(value -> value == null || value.isBlank());
        if (!expectedHeaders.isEmpty() && (header.size() != expectedHeaders.size()
                || IntStream.range(0, expectedHeaders.size()).anyMatch(index -> !expectedHeaders.get(index).equals(header.get(index))))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 表头与当前模板不一致，请重新下载模板");
        }
        List<ExcelDataRow> result = new ArrayList<>();
        for (RawExcelRow rawRow : rawRows) {
            // 错列内容如果被忽略，原本要更新的字段可能被当作有意清空。
            for (var cell : rawRow.values().entrySet()) {
                if (!header.containsKey(cell.getKey()) && cell.getValue() != null && !cell.getValue().isBlank()) {
                    throw new BizException(ResultEnum.PARAM_ERROR,
                            "Excel 第 " + rawRow.rowNumber() + " 行 " + CellReference.convertNumToColString(cell.getKey()) + " 列超出表头范围");
                }
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (Map.Entry<Integer, String> column : header.entrySet()) {
                String value = rawRow.values().get(column.getKey());
                if (value != null && value.length() > MAX_CELL_LENGTH) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "Excel 单元格超过最大 4000 字符");
                }
                row.put(column.getValue(), value == null ? "" : value.trim());
            }
            if (row.values().stream().anyMatch(value -> !value.isBlank())) {
                result.add(new ExcelDataRow(rawRow.rowNumber(), Map.copyOf(row)));
            }
        }
        return result;
    }

    private record RawExcelRow(int rowNumber, Map<Integer, String> values) {
    }

    /** 在映射业务行前拒绝公式和外部链接，避免导入文件携带可执行或远程引用语义。 */
    private void validateSafeWorkbook(byte[] content) {
        try (OPCPackage packageFile = OPCPackage.open(new ByteArrayInputStream(content));
                XSSFWorkbook workbook = new XSSFWorkbook(packageFile)) {
            if (workbook.isMacroEnabled()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Excel 不允许使用启用宏的工作簿");
            }
            if (workbook.getNumberOfSheets() != 1) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Excel 必须且只能包含一个工作表");
            }
            if (!workbook.getExternalLinksTable().isEmpty()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Excel 不允许包含外部链接");
            }
            // 工作簿的外部引用表不包含普通超链接和外部图片，需同时检查文件包及各部件声明的关系。
            rejectExternalLinks(packageFile.getRelationships());
            for (var part : packageFile.getParts()) {
                if (!part.isRelationshipPart()) {
                    rejectExternalLinks(part.getRelationships());
                }
            }
            for (var sheet : workbook) {
                if (sheet.getPhysicalNumberOfRows() > MAX_ROWS + 1) {
                    throw new BizException(ResultEnum.PARAM_ERROR, "Excel 超过最大 10000 行");
                }
                for (var row : sheet) {
                    if (row.getLastCellNum() > MAX_COLUMNS) {
                        throw new BizException(ResultEnum.PARAM_ERROR, "Excel 超过最大 64 列");
                    }
                    for (var cell : row) {
                        if (cell.getCellType() == CellType.FORMULA) {
                            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 不允许包含公式");
                        }
                    }
                }
            }
        } catch (BizException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Excel 文件结构无效");
        }
    }

    private void rejectExternalLinks(Iterable<PackageRelationship> relationships) {
        for (var relationship : relationships) {
            if (relationship.getTargetMode() == TargetMode.EXTERNAL) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Excel 不允许包含外部链接");
            }
        }
    }

    /** 仅供单向展示文件使用。可回导的 XLSX 列直接写字符串单元格，不插入字面单引号。 */
    public String safeText(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return "=+-@".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
    }

    /** 生成过程中即阻止超限，避免先在堆内形成任意大的 XLSX 后再检查。 */
    private static final class LimitedByteArrayOutputStream extends ByteArrayOutputStream {
        private final int maxBytes;

        private LimitedByteArrayOutputStream(int maxBytes) {
            this.maxBytes = maxBytes;
        }

        @Override
        public synchronized void write(int value) {
            ensureCapacityWithinLimit(1);
            super.write(value);
        }

        @Override
        public synchronized void write(byte[] bytes, int offset, int length) {
            ensureCapacityWithinLimit(length);
            super.write(bytes, offset, length);
        }

        private void ensureCapacityWithinLimit(int additionalBytes) {
            if ((long) count + additionalBytes > maxBytes) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Excel 导出文件超过最大 20MB");
            }
        }
    }
}
