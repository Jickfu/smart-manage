package sm.domain.sys.development.report.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.contract.ConversionStatistics;
import sm.domain.sys.development.billconversion.contract.ConversionStatistics.Allocation;
import sm.domain.sys.development.billconversion.contract.ConversionStatistics.Binding;
import sm.domain.sys.development.billconversion.contract.ConversionStatistics.Source;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Entry;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportTable;
import sm.domain.sys.development.report.contract.ReportTable.Column;
import sm.domain.sys.development.report.contract.ReportTable.Row;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.ReportQueryVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.report.service.ReportChecks.check;

/** 单据按批加载，分配按行键索引。先收拢子行再合并进度，禁止把上游分配与下游计划同时展开。 */
@Component
@RequiredArgsConstructor
class ReportLines implements ConversionStatistics.Publication {
    private final ReportStore store;
    private final BillProjection projection;
    private final ConversionStatistics conversions;

    private static Entry entry(BillDescriptor descriptor, String id) {
        return descriptor.entries().stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "报表引用的分录已不存在，请重新绑定"));
    }

    private static Stream<Field> columns(BillDescriptor descriptor, Entry main) {
        var parent = main.parentEntryId() == null ? Stream.<Field>empty() : entry(descriptor, main.parentEntryId()).fields().stream();
        return Stream.concat(Stream.concat(descriptor.fields().stream(), parent), main.fields().stream());
    }

    private static boolean numeric(Field field) {
        return "DECIMAL".equals(field.type()) || "INTEGER".equals(field.type());
    }

    static void validate(ReportDefinition model, BillDescriptor descriptor) {
        var lines = model.lines();
        check(lines.mode() != null && Set.of("DETAIL", "PROGRESS", "ALLOCATION").contains(lines.mode()), "请选择明细、执行进度或来源分配");
        var main = entry(descriptor, lines.entryId());
        var allowed = columns(descriptor, main).map(Field::id).collect(Collectors.toSet());
        var columns = lines.columns();
        check(columns != null && !columns.isEmpty() && columns.size() <= 24 && columns.stream().distinct().count() == columns.size() && allowed.containsAll(columns), "请选择最多 24 个单头或本行字段，不允许重复或跨分录取值");
        check(main.fields().stream().anyMatch(field -> columns.contains(field.id())), "至少选择一个主分录字段");
        check(lines.sortFieldId() == null || columns.contains(lines.sortFieldId()), "排序字段应包含在输出列中");
        check(lines.unitFieldId() == null || columns.contains(lines.unitFieldId()) && columns(descriptor, main).anyMatch(field -> field.id().equals(lines.unitFieldId()) && Set.of("TEXT", "ENUM", "REFERENCE").contains(field.type())), "单位或币种应选用输出列中的文本、枚举或引用字段");
        check(model.fieldId() == null || columns.contains(model.fieldId()), "合计指标应包含在输出列中");
        if (!lines.chain()) {
            check(lines.ruleNumber() == null && lines.measuredEntryId() == null && lines.measureFieldId() == null, "普通明细不能携带规则配置");
            return;
        }
        check(lines.ruleNumber() != null && !lines.ruleNumber().isBlank() && lines.ruleNumber().length() <= 120, "请选择已发布的分次下推规则");
        var measured = entry(descriptor, lines.measuredEntryId());
        check(measured.fields().stream().anyMatch(field -> field.id().equals(lines.measureFieldId()) && numeric(field)), "规则计量字段不可用");
        boolean own = main.id().equals(measured.id());
        check(own || main.id().equals(measured.parentEntryId()), "只能汇总本行或直接子行的关联事实");
        if ("ALLOCATION".equals(lines.mode())) {
            check(own && model.fieldId() == null, "分配明细仅能累计本次分配值，不能累计来源数量");
        } else {
            // 交货计划计量必须回到声明的物料数量，单价和金额虽为数值也不能作为欠交基数。
            check(model.fieldId() != null && (own
                    ? model.fieldId().equals(lines.measureFieldId())
                    : model.fieldId().equals(measured.parentQuantityFieldId()) && lines.measureFieldId().equals(measured.quantityFieldId())), "进度指标必须匹配原始数量与计划数量的计量关系");
        }
    }

    @Override
    public void verify(String sourceKey, String ruleNumber) {
        for (var model : store.dependingOn(Set.of(ruleNumber))) {
            check(model.objectKey().equals(sourceKey), "计量规则与现有进度报表的来源不一致，请协同发布");
            binding(model);
        }
    }

    Binding binding(ReportDefinition model) {
        var lines = model.lines();
        if (!lines.chain()) {
            return null;
        }
        return conversions.bindings(model.objectKey()).stream().filter(item -> item.number().equals(lines.ruleNumber())
                && item.entryId().equals(lines.measuredEntryId()) && item.quantityFieldId().equals(lines.measureFieldId())).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.DATA_CONFLICT, "报表绑定的分次规则或计量字段已变化，请重新发布"));
    }

    void authorize(ReportDefinition model) {
        var descriptor = projection.authorize(model.objectKey(), model.sourceVersion(), model.lines().fields(model.fieldId()));
        validate(model, descriptor);
        binding(model);
    }

    ReportQueryVO execute(ReportDefinition model, int version, BillStatistics.Filter filter, ReportForms.Query query) {
        var lines = model.lines();
        var allowed = Set.copyOf(model.statuses());
        check(filter.status() == null || Set.of("A", "B", "C").contains(filter.status()), "单据状态无效");
        check(query.keyword() == null || query.keyword().length() <= 120, "筛选词过长");
        check(query.terms() == null || query.terms().size() <= 8 && query.terms().entrySet().stream().allMatch(term -> lines.columns().contains(term.getKey()) && term.getValue() != null && !term.getValue().isBlank() && term.getValue().length() <= 120), "请按已发布的输出列筛选，最多八列，每列不超过 120 字");
        check(query.progress() == null || "PROGRESS".equals(lines.mode()) && Set.of("OPEN", "DONE").contains(query.progress()), "当前报表不支持此进度条件");
        if (filter.status() != null && !allowed.isEmpty() && !allowed.contains(filter.status())) {
            var descriptor = projection.authorize(model.objectKey(), model.sourceVersion(), lines.fields(model.fieldId()));
            validate(model, descriptor);
            binding(model);
            return assemble(model, version, filter, query, descriptor, List.of(), List.of());
        }
        var selected = filter.status() == null ? allowed : Set.of(filter.status());
        var source = projection.load(model.objectKey(), model.sourceVersion(), lines.fields(model.fieldId()), new BillProjection.Range(filter.startDate(), filter.endDate(), selected, null));
        validate(model, source.descriptor());
        var rule = binding(model);
        var documents = source.documents();
        var main = entry(source.descriptor(), lines.entryId());
        var measured = rule == null ? main : entry(source.descriptor(), rule.entryId());
        var keys = documents.stream().flatMap(bill -> bill.entries().getOrDefault(measured.key(), List.of()).stream()
                .map(row -> new Source(bill.header().id(), row.id()))).collect(Collectors.toSet());
        var facts = rule == null || keys.isEmpty() ? List.<Allocation>of() : conversions.allocations(rule, keys);
        check(facts.size() <= BillProjection.LIMIT, "分配过多，请缩小业务日期范围");
        return assemble(model, version, filter, query, source.descriptor(), documents, facts);
    }

    static List<Column> outputColumns(ReportDefinition model, BillDescriptor descriptor) {
        var lines = model.lines();
        var main = entry(descriptor, lines.entryId());
        var measured = lines.chain() ? entry(descriptor, lines.measuredEntryId()) : main;
        var fields = columns(descriptor, main).collect(Collectors.toMap(Field::id, Function.identity()));
        var columns = new ArrayList<Column>();
        columns.add(new Column("$number", "单据编号", false));
        columns.add(new Column("$date", "业务日期", false));
        columns.add(new Column("$status", "状态", false));
        for (String id : lines.columns()) {
            var field = fields.get(id);
            columns.add(new Column(id, field.name(), id.equals(model.fieldId())));
        }
        boolean allocations = "ALLOCATION".equals(lines.mode());
        if (allocations) {
            columns.add(new Column("$target", "目标单据", false));
            columns.add(new Column("$initial", "首次分配", true));
            columns.add(new Column("$release", "释放原因", false));
        }
        if (lines.chain()) {
            if (!allocations) {
                columns.add(new Column("$planned", main.equals(measured) ? "本行数量" : "已分配计划", true));
                columns.add(new Column("$available", "还可下推", true));
                columns.add(new Column("$pending", "待执行", true));
            }
            columns.add(new Column("$occupied", "关联占用", true));
            columns.add(new Column("$effective", "生效数量", true));
        }
        return columns;
    }

    static ReportQueryVO assemble(ReportDefinition model, int version, BillStatistics.Filter filter, ReportForms.Query query, BillDescriptor descriptor, List<BillDocument> documents, List<Allocation> facts) {
        var lines = model.lines();
        var main = entry(descriptor, lines.entryId());
        var measured = lines.chain() ? entry(descriptor, lines.measuredEntryId()) : main;
        var bySource = facts.stream().collect(Collectors.groupingBy(Allocation::source));
        var fields = columns(descriptor, main).collect(Collectors.toMap(Field::id, Function.identity()));
        var columns = outputColumns(model, descriptor);
        boolean allocations = "ALLOCATION".equals(lines.mode());
        var rows = new ArrayList<Row>();
        var unitIdentities = new HashMap<String, String>();
        for (var document : documents) {
            // 父行只与本单的实际子行相连。无计划和无入库的父行仍须保留。

            // 查询计划明细时，按真实父行取得物料、单位等维度，只允许汇总计划本身的度量。
            var parent = main.parentEntryId() == null ? null : entry(descriptor, main.parentEntryId());
            var parents = parent == null
                    ? Map.<Long, BillDocument.Row>of()
                    : document.entries().getOrDefault(parent.key(), List.of()).stream()
                            .collect(Collectors.toMap(BillDocument.Row::id, Function.identity()));
            var children = new HashMap<Long, List<BillDocument.Row>>();
            if (!main.equals(measured)) {
                for (var child : document.entries().getOrDefault(measured.key(), List.of())) {
                    check(child.parentRowId() != null, "计划缺少真实父行，不能汇总");
                    children.computeIfAbsent(child.parentRowId(), ignored -> new ArrayList<>()).add(child);
                }
            }
            for (var line : document.entries().getOrDefault(main.key(), List.of())) {
                var header = document.header();
                var cells = new LinkedHashMap<String, String>();
                cells.put("$number", header.number());
                cells.put("$date", header.bizDate().toString());
                cells.put("$status", header.billStatus());
                for (String id : lines.columns()) {
                    var field = fields.get(id);
                    var values = descriptor.fields().contains(field) ? document.head() : line.data();
                    if (parent != null && parent.fields().contains(field)) {
                        check(line.parentRowId() != null && parents.containsKey(line.parentRowId()), "计划缺少对应物料行，无法读取上级维度");
                        values = parents.get(line.parentRowId()).data();
                    }
                    var text = BillProjection.text(values, field);
                    if (id.equals(lines.unitFieldId()) && text != null) {
                        // 标签不能代表唯一单位。显示名相同但引用或枚举编码不同的单元不能合并，也不泄露内部标识。
                        var refs = values.references().get(field.key());
                        var raw = values.values().get(field.key());
                        check(refs != null ? refs.size() == 1 : raw instanceof String, "计量单位须绑定单值字段");
                        String identity = refs != null ? Long.toString(refs.getFirst().id()) : raw.toString();
                        var previous = unitIdentities.putIfAbsent(text, identity);
                        check(previous == null || previous.equals(identity), "发现同名但编码不同的单位或币种，请核对单位资料后重新查询");
                    }
                    cells.put(id, text);
                }
                String unit = lines.unitFieldId() == null ? Objects.toString(model.unit(), "") : cells.get(lines.unitFieldId());
                check(unit != null && (lines.unitFieldId() == null || !unit.isBlank()), "单位或币种为空，无法确认汇总范围");
                String group = "MONTH".equals(model.grouping()) ? YearMonth.from(header.bizDate()).toString() : header.billStatus();
                if (allocations) {
                    for (var allocation : bySource.getOrDefault(new Source(header.id(), line.id()), List.of())) {
                        var detail = new LinkedHashMap<>(cells);
                        detail.put("$target", allocation.targetNumber());
                        detail.put("$initial", allocation.original().toPlainString());
                        detail.put("$occupied", allocation.occupied().toPlainString());
                        detail.put("$effective", allocation.effective().toPlainString());
                        detail.put("$release", allocation.releaseReason());
                        add(rows, query, new Row(Long.toString(header.id()), Long.toString(allocation.allocationId()), group, unit, detail));
                    }
                    continue;
                }
                if (lines.chain()) {
                    var contributors = main.equals(measured) ? List.of(line) : children.getOrDefault(line.id(), List.of());
                    var quantity = measured.fields().stream().filter(field -> field.id().equals(lines.measureFieldId())).findFirst().orElseThrow();
                    BigDecimal planned = BigDecimal.ZERO;
                    BigDecimal occupied = BigDecimal.ZERO;
                    BigDecimal effective = BigDecimal.ZERO;
                    for (var child : contributors) {
                        String amount = BillProjection.text(child.data(), quantity);
                        check(amount != null, "计量字段缺失，不能计算执行数量");
                        planned = planned.add(new BigDecimal(amount));
                        for (var fact : bySource.getOrDefault(new Source(header.id(), child.id()), List.of())) {
                            occupied = occupied.add(fact.occupied());
                            effective = effective.add(fact.effective());
                        }
                    }
                    var original = cells.get(model.fieldId());
                    check(original != null, "本行原始数量为空，无法计算进度");
                    var pending = new BigDecimal(original).subtract(effective);
                    if (query.progress() != null && ("DONE".equals(query.progress()) != (pending.signum() <= 0))) {
                        continue;
                    }
                    cells.put("$planned", planned.toPlainString());
                    cells.put("$occupied", occupied.toPlainString());
                    cells.put("$effective", effective.toPlainString());
                    cells.put("$available", planned.subtract(occupied).toPlainString());
                    cells.put("$pending", pending.toPlainString());
                }
                add(rows, query, new Row(Long.toString(header.id()), Long.toString(line.id()), group, unit, cells));
            }
        }
        if (lines.sortFieldId() != null) {
            var field = fields.get(lines.sortFieldId());
            Comparator<String> order = numeric(field) ? Comparator.comparing(BigDecimal::new) : Comparator.naturalOrder();
            rows.sort(Comparator.comparing(row -> row.cells().get(field.id()), Comparator.nullsLast(lines.descending() ? order.reversed() : order)));
        }
        var byUnit = rows.stream().collect(Collectors.groupingBy(Row::unit, LinkedHashMap::new, Collectors.toList()));
        var totals = new ArrayList<ReportTable.Subtotal>();
        byUnit.forEach((unit, items) -> {
            var sums = new LinkedHashMap<String, String>();
            columns.stream().filter(Column::numeric).forEach(column -> sums.put(column.id(), sum(items, column.id())));
            totals.add(new ReportTable.Subtotal(unit, items.size(), sums));
        });
        var groups = rows.stream().collect(Collectors.groupingBy(Row::group)).entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(item -> new BillStatistics.Group(item.getKey(), item.getValue().size(), sum(item.getValue(), model.fieldId()))).toList();
        check(groups.size() <= 120, "分组过多，请缩小日期范围");
        var summary = new BillStatistics.Summary(rows.size(), sum(rows, model.fieldId()), groups, descriptor.operations().contains(BillDescriptor.Operation.WORKFLOW));
        return new ReportQueryVO(model, version, filter.startDate(), filter.endDate(), summary, new ReportTable(columns, rows, totals), LocalDateTime.now());
    }

    private static void add(List<Row> rows, ReportForms.Query query, Row row) {
        // 仅按已授权且实际可见的显示值匹配，筛选先于分组和全部输出。
        if (query.terms() != null && query.terms().entrySet().stream().anyMatch(term -> !Objects.toString(row.cells().get(term.getKey()), "").contains(term.getValue().strip()))) {
            return;
        }
        if (query.keyword() == null || query.keyword().isBlank() || row.cells().values().stream().filter(Objects::nonNull).anyMatch(value -> value.contains(query.keyword().strip()))) {
            rows.add(row);
        }
    }

    private static String sum(List<Row> rows, String field) {
        if (field == null || rows.stream().map(Row::unit).distinct().limit(2).count() > 1) {
            return null;
        }
        return rows.stream().map(row -> row.cells().get(field)).filter(Objects::nonNull).map(BigDecimal::new).reduce(BigDecimal::add).map(BigDecimal::toPlainString).orElse(null);
    }
}
