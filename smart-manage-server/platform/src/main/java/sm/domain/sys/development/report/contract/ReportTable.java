package sm.domain.sys.development.report.contract;

import java.util.List;
import java.util.Map;

/** 展示、导出、打印共用同一组有序列。业务数值和 ID 使用无损文本，缺值不强制转成零。 */
public record ReportTable(List<Column> columns, List<Row> rows, List<Subtotal> subtotals) {
    public record Column(String id, String title, boolean numeric) {
    }

    public record Row(String billId, String lineId, String group, String unit, Map<String, String> cells) {
    }

    public record Subtotal(String unit, int count, Map<String, String> totals) {
    }
}
