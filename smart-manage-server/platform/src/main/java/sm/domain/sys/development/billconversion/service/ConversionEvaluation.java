package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionTraceVO;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Assignment;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Calculation;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Detail;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Plan;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Rows;
import sm.domain.sys.development.billconversion.service.ConversionExpressions.Frame;
import sm.domain.sys.development.billconversion.service.ConversionExpressions.Result;
import sm.domain.sys.development.billdesign.contract.BillDocument.Data;
import sm.domain.sys.development.billdesign.contract.BillDocument.Row;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.system.exception.BizException;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 每次试算独占一个计算上下文。取值或权限异常时只返回定位诊断，绝不返回部分草稿和追踪。 */
final class ConversionEvaluation {
    private record Selected(Row row, int position) {
    }

    private final Plan plan;
    private final List<ConversionTraceVO> traces = new ArrayList<>();
    private final Map<String, List<Selected>> quantityRows = new LinkedHashMap<>();
    private final Map<String, List<Long>> rowSources = new LinkedHashMap<>();
    private String scope = "head";
    private String fieldId;
    private Integer row;
    private Integer sourcePosition;

    ConversionEvaluation(Plan plan) {
        this.plan = plan;
    }

    List<Row> eligible(Frame head, Rows selection) {
        return select(head, selection).stream().map(Selected::row).toList();
    }

    Calculation run(Frame head, long orgId, Map<String, Map<Long, BigDecimal>> quantities) {
        try {
            prepareQuantities(head, quantities);
            fieldId = "bizDate";
            var date = plan.date().read(head);
            check(date.value() != null, "目标业务日期不能为空");
            trace(date, List.of());
            var values = assign(head);
            var entries = new LinkedHashMap<String, List<Map<String, Object>>>();
            for (var detail : plan.details().values()) {
                entries.put(detail.target().key(), generate(head, detail));
            }
            scope = "probe";
            row = null;
            for (var probe : plan.probes().entrySet()) {
                fieldId = probe.getKey();
                trace(probe.getValue().read(head), List.of());
            }
            var draft = new BillDraft(orgId, LocalDate.parse((String) date.value()), values, entries);
            return new Calculation(draft, List.copyOf(traces), List.of(), Map.copyOf(rowSources));
        } catch (BizException failure) {
            String context = sourcePosition == null ? "" : "源分录第" + sourcePosition + "行，";
            var issue = new ConversionIssueVO(scope, fieldId, row, context + failure.getMsg());
            return new Calculation(null, List.of(), List.of(issue), Map.of());
        }
    }

    /** 按源单原值筛选并保留原行号。单头汇总先于分录赋值，两者必须共用同一次选行的数量。 */
    private void prepareQuantities(Frame head, Map<String, Map<Long, BigDecimal>> quantities) {
        for (var detail : plan.details().values()) {
            if (detail.sourceQuantity() == null) {
                continue;
            }
            scope = detail.target().id();
            fieldId = detail.targetQuantity().id();
            var sourceId = detail.rows().source().id();
            var amounts = quantities == null ? null : quantities.getOrDefault(sourceId, Map.of());
            check(quantities == null || amounts != null, "请核对本次下推的源行数量");
            var rows = new ArrayList<Selected>();
            for (var selected : select(head, detail.rows())) {
                var original = selected.row();
                if (amounts != null && !amounts.containsKey(original.id())) {
                    continue;
                }
                sourcePosition = selected.position();
                var available = detail.quantity(original);
                if (amounts == null) {
                    rows.add(selected);
                    continue;
                }
                var amount = amounts.get(original.id());
                detail.checkAmount(amount);
                check(amount.compareTo(available) <= 0, "本次数量不能超过源数量");
                var values = new LinkedHashMap<>(original.data().values());
                values.put(detail.sourceQuantity().key(), amount.stripTrailingZeros().toPlainString());
                var adjusted = new Row(original.id(), new Data(values, original.data().references()), original.parentRowId());
                rows.add(new Selected(adjusted, selected.position()));
            }
            sourcePosition = null;
            check(amounts == null || amounts.size() == rows.size(), "所选源行不存在或不符合当前分录条件");
            quantityRows.put(sourceId, rows);
        }
        scope = "head";
        fieldId = null;
        check(quantities == null || quantityRows.keySet().containsAll(quantities.keySet()), "所选分录未配置分次下推");
        check(quantityRows.isEmpty() || quantityRows.values().stream().anyMatch(items -> !items.isEmpty()), "请至少选择一条符合条件的源行");
    }

    private List<Map<String, Object>> generate(Frame head, Detail detail) {
        scope = detail.target().id();
        fieldId = null;
        row = null;
        rowSources.put(detail.target().key(), List.of());
        if (detail.rows() == null) {
            return List.of();
        }
        var selected = detail.sourceQuantity() == null ? select(head, detail.rows()) : quantityRows.get(detail.rows().source().id());
        check(selected.size() <= 100, "每个目标分录最多生成100行");
        fieldId = "";
        var ids = selected.stream().map(item -> item.row().id()).toList();
        rowSources.put(detail.target().key(), ids);
        trace(new Result(null, "从“" + detail.rows().source().name() + "”逐行生成" + selected.size() + "行"), ids);
        var result = new ArrayList<Map<String, Object>>();
        for (var source : selected) {
            row = result.size() + 1;
            sourcePosition = source.position();
            result.add(assign(head.at(source.row())));
        }
        sourcePosition = null;
        return result;
    }

    private List<Selected> select(Frame head, Rows selection) {
        var rows = head.document().entries().get(selection.source().key());
        check(rows != null, "源分录未提供或不可读");
        var selected = new ArrayList<Selected>();
        var controlled = quantityRows.get(selection.source().id());
        if (controlled != null) {
            // 汇总的条件同样读取原数量，命中后才用分次选定的数量取值。
            for (var item : controlled) {
                sourcePosition = item.position();
                if (selection.filter().test(head.at(rows.get(item.position() - 1)))) {
                    selected.add(item);
                }
            }
            sourcePosition = null;
            return selected;
        }
        for (int index = 0; index < rows.size(); index++) {
            sourcePosition = index + 1;
            var item = rows.get(index);
            if (selection.filter().test(head.at(item))) {
                selected.add(new Selected(item, sourcePosition));
            }
        }
        sourcePosition = null;
        return selected;
    }

    private Map<String, Object> assign(Frame frame) {
        var values = new LinkedHashMap<String, Object>();
        for (var step : plan.assignments().getOrDefault(scope, List.of())) {
            fieldId = step.field().id();
            var sources = new ArrayList<Long>();
            Result result;
            if (step.aggregate() != null) {
                result = aggregate(frame, step, sources);
            } else {
                if (frame.row() != null) {
                    sources.add(frame.row().id());
                }
                result = step.expression().read(frame);
            }
            // 零、false 和空数组都是合法取值；缺省字段与显式赋空在目标默认规则中的行为不同。
            if (result.value() == null) {
                check(!"ERROR".equals(step.onNull()), "取值为空，请核对数据或空值处理方式");
                if ("OMIT".equals(step.onNull())) {
                    trace(result.prefix("空值，交由目标处理。"), sources);
                    continue;
                }
                result = result.prefix("写入空值。");
            }
            ConversionType.of(step.field()).validate(result.value());
            check(!step.field().required() || !ConversionType.empty(result.value()), "目标必填字段未取到有效值");
            values.put(step.field().key(), result.value());
            trace(result, sources);
        }
        return values;
    }

    private Result aggregate(Frame head, Assignment step, List<Long> sources) {
        var rows = select(head, step.rows());
        var range = "“" + step.rows().source().name() + "”筛选后" + rows.size() + "行，";
        if ("COUNT".equals(step.aggregate().mode())) {
            rows.forEach(source -> sources.add(source.row().id()));
            return new Result(Integer.toString(rows.size()), range + "计数");
        }
        if ("FIRST".equals(step.aggregate().mode())) {
            if (rows.isEmpty()) {
                return new Result(null, range + "无首行");
            }
            var first = rows.getFirst();
            sourcePosition = first.position();
            sources.add(first.row().id());
            var result = step.expression().read(head.at(first.row())).prefix(range + "首行 · ");
            sourcePosition = null;
            return result;
        }
        var sum = BigDecimal.ZERO;
        var origins = new LinkedHashMap<String, Integer>();
        for (var source : rows) {
            sourcePosition = source.position();
            var item = step.expression().read(head.at(source.row()));
            if (item.value() == null) {
                check(step.aggregate().skipNull(), "合计遇到空值，请核对源数据或启用跳过空值");
                continue;
            }
            sum = sum.add(new BigDecimal((String) item.value()));
            sources.add(source.row().id());
            origins.merge(item.description(), 1, Integer::sum);
        }
        sourcePosition = null;
        var summary = new StringBuilder(range).append("合计").append(sources.size()).append("行");
        origins.forEach((origin, count) -> summary.append("，").append(origin).append(" × ").append(count));
        return new Result(sum.stripTrailingZeros().toPlainString(), summary.toString());
    }

    private void trace(Result result, List<Long> sources) {
        traces.add(new ConversionTraceVO(scope, fieldId, row, List.copyOf(sources), result.description(), result.value()));
    }
}
