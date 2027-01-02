package sm.domain.sys.development.billprint.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.report.contract.ReportTable;
import sm.domain.sys.development.report.model.vo.ReportQueryVO;
import sm.system.bill.BillStatusPolicy;

/** 渲染前先将可见业务值转换为只含文本的纸面行。文件复核使用完全相同的结构，不把取数时间和排版缓存混入摘要。 */
record PrintDocument(PrintTemplate template, List<Line> lines) {
    private static final BillStatusPolicy STATUSES = BillStatusPolicy.standard();
    record Line(List<String> cells, List<String> labels, boolean highlighted, boolean breakBefore, boolean keepNext, int indent,
            String unit, String metric, String value, PrintGraphics.Codes codes) {
        Line(List<String> cells, List<String> labels, boolean highlighted, boolean breakBefore, boolean keepNext, int indent,
                String unit, String metric, String value) {
            this(cells, labels, highlighted, breakBefore, keepNext, indent, unit, metric, value, null);
        }

        Line(List<String> cells, List<String> labels, boolean highlighted, boolean breakBefore, boolean keepNext, int indent) {
            this(cells, labels, highlighted, breakBefore, keepNext, indent, null, null, null);
        }
    }

    private static Line text(String text, boolean highlighted, boolean separate) {
        return new Line(List.of(text), List.of(), highlighted, separate, false, 0);
    }

    static PrintDocument sample(PrintTemplate template, BillDescriptor descriptor, List<String> reportLabels) {
        var lines = new ArrayList<Line>();
        lines.add(new Line(List.of("示例数据 · 不读取业务记录"), List.of(), true, false, false, 0, null, null, null,
                PrintGraphics.codes(template, field -> "DEMO-000001")));
        if (descriptor != null) {
            for (var field : fields(descriptor.fields(), template.head())) {
                lines.add(text(field.name() + "    示例", false, false));
            }
        }
        if (descriptor != null && template.entryId() == null) {
            return new PrintDocument(template, lines);
        }
        var fields = descriptor != null ? labels(fields(entry(descriptor, template.entryId()).fields(), template.columns())) : reportLabels;
        for (int index = 1; index <= 3; index++) {
            lines.add(new Line(java.util.Collections.nCopies(fields.size(), "示例 " + index), fields, false, false, false, 0));
            if (template.childId() != null) {
                var children = labels(fields(entry(descriptor, template.childId()).fields(), template.children()));
                lines.add(new Line(java.util.Collections.nCopies(children.size(), "示例子行"), children, false, false, false, 16));
            }
        }
        return new PrintDocument(template, lines);
    }

    private static List<BillDescriptor.Field> fields(List<BillDescriptor.Field> available, List<String> selected) {
        return selected.stream().map(id -> available.stream().filter(field -> field.id().equals(id)).findFirst().orElseThrow()).toList();
    }

    private static List<String> labels(List<BillDescriptor.Field> fields) {
        return fields.stream().map(BillDescriptor.Field::name).toList();
    }

    private static BillDescriptor.Entry entry(BillDescriptor descriptor, String id) {
        return descriptor.entries().stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<String> cells(List<BillDescriptor.Field> fields, BillDocument.Data data) {
        return fields.stream().map(field -> Objects.toString(BillProjection.text(data, field), "")).toList();
    }

    static PrintDocument bills(PrintTemplate template, BillProjection.Result source) {
        var descriptor = source.descriptor();
        var head = fields(descriptor.fields(), template.head());
        var main = template.entryId() == null ? null : entry(descriptor, template.entryId());
        var child = template.childId() == null ? null : entry(descriptor, template.childId());
        var columns = main == null ? List.<BillDescriptor.Field>of() : fields(main.fields(), template.columns());
        var children = child == null ? List.<BillDescriptor.Field>of() : fields(child.fields(), template.children());
        var lines = new ArrayList<Line>();
        for (var bill : source.documents()) {
            // 码值只来自已通过投影授权、同时打印在纸面上的值。与单据标题一道参与摘要和分页。
            var codes = PrintGraphics.codes(template, id -> "$number".equals(id)
                    ? bill.header().number()
                    : BillProjection.text(bill.head(), head.stream().filter(field -> field.id().equals(id)).findFirst().orElseThrow()));
            lines.add(new Line(List.of("单据编号  " + bill.header().number() + "      业务日期  " + bill.header().bizDate()), List.of(),
                    true, template.pagePerBill() && !lines.isEmpty(), false, 0, null, null, null, codes));
            for (var field : head) {
                lines.add(text(field.name() + "    " + Objects.toString(BillProjection.text(bill.head(), field), ""), false, false));
            }
            if (main == null) {
                continue;
            }
            Map<Long, List<BillDocument.Row>> byParent = new HashMap<>();
            if (child != null) {
                for (var row : bill.entries().getOrDefault(child.key(), List.of())) {
                    PrintStore.check(row.parentRowId() != null, "子表缺少父行，无法打印");
                    byParent.computeIfAbsent(row.parentRowId(), ignored -> new ArrayList<>()).add(row);
                }
            }
            var rows = bill.entries().getOrDefault(main.key(), List.of());
            boolean first = true;
            for (var row : rows) {
                var nested = byParent.getOrDefault(row.id(), List.of());
                lines.add(new Line(cells(columns, row.data()), labels(columns), false, template.pagePerGroup() && !first, !nested.isEmpty(), 0, "", null, null));
                first = false;
                for (var detail : nested) {
                    lines.add(new Line(cells(children, detail.data()), labels(children), false, false, false, 16));
                }
                if (child != null && nested.isEmpty() && !template.hideEmpty()) {
                    lines.add(text(child.name() + "    无记录", false, false));
                }
            }
            if (template.subtotal()) {
                lines.add(text(main.name() + "    共 " + rows.size() + " 行", true, false));
            }
        }
        return new PrintDocument(template, lines);
    }

    static ReportTable table(ReportQueryVO result) {
        if (result.table() != null) {
            return result.table();
        }
        var fields = new ArrayList<ReportTable.Column>();
        fields.add(new ReportTable.Column("group", "MONTH".equals(result.definition().grouping()) ? "业务月份" : "单据状态", false));
        fields.add(new ReportTable.Column("count", "单据数", true));
        if (result.definition().fieldId() != null) {
            fields.add(new ReportTable.Column("sum", "合计" + Objects.toString(result.definition().unit(), ""), true));
        }
        var rows = result.summary().groups().stream().map(group -> new ReportTable.Row(null, null, group.key(), "",
                Map.of("group", group.key(), "count", Long.toString(group.count()), "sum", Objects.toString(group.total(), "")))).toList();
        return new ReportTable(fields, rows, List.of(new ReportTable.Subtotal("", rows.size(), Map.of("count", Long.toString(result.summary().count()), "sum", Objects.toString(result.summary().total(), "")))));
    }

    static List<String> values(ReportTable table, Map<String, String> row) {
        return table.columns().stream().map(col -> {
            var value = row.get(col.id());
            if ("$status".equals(col.id()) && value != null) {
                return STATUSES.requireKnown(value).name();
            }
            return Objects.toString(value, "");
        }).toList();
    }

    static List<String> total(ReportTable table, ReportTable.Subtotal subtotal) {
        var values = new ArrayList<>(values(table, subtotal.totals()));
        values.set(0, ("合计 " + subtotal.unit()).strip());
        return values;
    }

    static PrintDocument report(PrintTemplate template, ReportQueryVO result) {
        var table = table(result);
        var labels = table.columns().stream().map(ReportTable.Column::title).toList();
        var metric = table.columns().stream().filter(ReportTable.Column::numeric).findFirst().orElse(null);
        var lines = new ArrayList<Line>();
        lines.add(text(result.definition().name() + "    " + result.startDate() + " 至 " + result.endDate(), true, false));
        var groups = table.rows().stream().collect(Collectors.groupingBy(ReportTable.Row::group, java.util.LinkedHashMap::new, Collectors.toList()));
        boolean first = true;
        for (var group : groups.entrySet()) {
            boolean separate = template.pagePerGroup() && !first;
            first = false;
            if (result.table() != null && (template.pagePerGroup() || template.subtotal())) {
                lines.add(text("分组    " + group.getKey(), true, separate));
                separate = false;
            }
            for (var row : group.getValue()) {
                lines.add(new Line(values(table, row.cells()), labels, false, separate, false, 0,
                        row.unit(), metric == null ? null : metric.title(), metric == null ? null : row.cells().get(metric.id())));
                separate = false;
            }
            if (result.table() != null && template.subtotal()) {
                var grouped = group.getValue().stream().collect(Collectors.groupingBy(ReportTable.Row::unit, java.util.LinkedHashMap::new, Collectors.toList()));
                for (var unit : grouped.entrySet()) {
                    var sums = new HashMap<String, String>();
                    for (var column : table.columns()) {
                        if (column.numeric()) {
                            unit.getValue().stream().map(row -> row.cells().get(column.id())).filter(Objects::nonNull).map(BigDecimal::new).reduce(BigDecimal::add).ifPresent(value -> sums.put(column.id(), value.toPlainString()));
                        }
                    }
                    var values = new ArrayList<>(values(table, sums));
                    values.set(0, "组小计 " + unit.getKey());
                    lines.add(new Line(values, labels, true, false, false, 0));
                }
            }
        }
        for (var subtotal : table.subtotals()) {
            lines.add(new Line(total(table, subtotal), labels, true, false, false, 0));
        }
        return new PrintDocument(template, lines);
    }
}
