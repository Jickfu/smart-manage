package sm.domain.sys.development.billexchange.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillExchangeGateway;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.service.ExchangeTemplate.Binding;
import sm.system.excel.ExcelWorkbookService;

import static sm.domain.sys.development.billexchange.service.ExchangeTemplate.require;

/** 多张分录表按各自顺序并排输出，不产生笛卡尔积，分组标识只在当前文件中生效。 */
record ExchangeExport(List<String> headers, List<List<String>> rows) {
    static ExchangeExport prepare(BillExchangeGateway.Session session, BillExchangeForm form) {
        var columns = new ExchangeTemplate(session, form.getLayout()).select(form.getColumns());
        var selected = columns.stream().map(Binding::field).filter(Objects::nonNull).map(field -> field.id()).collect(Collectors.toSet());
        var ids = form.getIds();
        require(ids == null || !ids.isEmpty() && ids.size() <= ExcelWorkbookService.MAX_ROWS && ids.stream().allMatch(id -> id != null && id > 0)
                && new HashSet<>(ids).size() == ids.size(), "请核对勾选的数据范围");
        var query = new BillExchangeGateway.Query(form.getKeyword(), form.getTreeNodeId(), form.isIncludeNode(), form.isIncludeChildren(),
                form.getFilters(), form.getSortField(), form.getSortOrder(), ids);
        var records = session.export(query, selected, ExcelWorkbookService.MAX_ROWS);
        var rows = new ArrayList<List<String>>();
        int group = 0;
        for (var record : records) {
            group++;
            var bill = record.bill();
            int lines = Math.max(1, bill.entries().values().stream().mapToInt(List::size).max().orElse(0));
            require(lines + rows.size() <= ExcelWorkbookService.MAX_ROWS, "单次导出最多 10000 行，请缩小范围");
            for (int index = 0; index < lines; index++) {
                var row = new ArrayList<String>();
                for (var column : columns) {
                    row.add(value(record, column, group, index));
                }
                rows.add(row);
            }
        }
        return new ExchangeExport(columns.stream().map(Binding::title).toList(), rows);
    }

    private static String value(BillExchangeGateway.Record record, Binding column, int group, int index) {
        var bill = record.bill();
        if (column.field() == null) {
            return switch (column.key()) {
                case ExchangeTemplate.GROUP -> Integer.toString(group);
                case ExchangeTemplate.DATE -> bill.header().bizDate().toString();
                case ExchangeTemplate.NUMBER -> bill.header().number();
                case ExchangeTemplate.STATUS -> bill.header().billStatus();
                case ExchangeTemplate.ENABLED -> Boolean.TRUE.equals(record.enabled()) ? "是" : "否";
                case ExchangeTemplate.PARENT -> Objects.requireNonNullElse(record.parentNumber(), "");
                default -> throw new IllegalStateException("未知交换系统列");
            };
        }
        var data = bill.head();
        if (!"head".equals(column.entity())) {
            var entries = bill.entries().getOrDefault(column.entity(), List.of());
            data = index < entries.size() ? entries.get(index).data() : null;
        }
        return ExchangeCells.output(column.field(), data);
    }
}
