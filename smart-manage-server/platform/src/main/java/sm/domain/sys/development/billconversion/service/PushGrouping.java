package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Grouping;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Target;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm.Part;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillDraft;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 分配以一条计量路径为单位。先按单头分单，再在各单内部合行，保留每笔来源。 */
final class PushGrouping {
    private PushGrouping() {
    }
    record Split(int index, Part part, BillDraft draft) {
    }

    record Group(BillDraft draft, List<List<Split>> lines) {
    }

    static void verify(ConversionRuleForm rule, BillDescriptor target, Map<String, ConversionCompiler.Detail> details, Set<Target> mapped) {
        var config = rule.grouping();
        check(rule.writebacks().isEmpty(), "多来源需按行计量，不能把整个目标金额反写给每张源单");
        check(rule.plugins().isEmpty(), "分组转换需要按组执行的处理器，不能重复调用单来源插件");
        var generated = details.values().stream().filter(item -> item.rows() != null).toList();
        check(generated.size() == 1 && generated.getFirst().sourceQuantity() != null, "分组转换请选择一张逐行生成并启用分次计量的目标分录");
        var detail = generated.getFirst();
        check(detail.target().parentEntryId() == null, "请选择主分录接收分配，子分录由目标按父行生成");
        check("METADATA".equals(target.definitionSource()), "分组接收方需使用设计单据的明细保存与分配能力");
        var header = target.fields();
        var rows = detail.target().fields();
        for (var id : config.parameters()) {
            boolean head = has(header, id);
            var field = field(head ? header : rows, id);
            check(field.writable() && !field.type().startsWith("MULTI") && !Set.of("BOOLEAN", "ENUM").contains(field.type()), "请选择可写的文本、数值、日期或单选引用");
            check(mapped.add(new Target(head ? "head" : detail.target().id(), id)), "分配参数不能同时配置映射：" + field.name());
        }
        check(!config.lineFields().contains(detail.targetQuantity().id()), "数量不能作为合行键");
        for (var id : config.headFields()) {
            check(has(header, id) && mapped.contains(new Target("head", id)), "单头分组字段须有取值");
        }
        for (var id : config.lineFields()) {
            check(has(rows, id) && mapped.contains(new Target(detail.target().id(), id)), "合行字段须有取值");
        }
        config.reductions().forEach((id, mode) -> {
            boolean head = has(header, id);
            var field = field(head ? header : rows, id);
            check(mapped.contains(new Target(head ? "head" : detail.target().id(), id)) && !id.equals(detail.targetQuantity().id())
                    && !config.headFields().contains(id) && !config.lineFields().contains(id), "归并字段须有取值且不能为计量或分组字段");
            // 单头值会出现在每个拆分项上，缺少明确分摊依据时不能按分配笔数求和。
            check(!head || !"SUM".equals(mode), "单头字段不能按明细分配重复累加");
            check(!"JOIN".equals(mode) || "TEXT".equals(field.type()), "仅文本可以拼接");
            check(!Set.of("MIN", "MAX", "SUM").contains(mode) || ConversionType.of(field).numeric(), "仅数值可求和或求最值");
        });
    }

    private static boolean has(List<Field> fields, String id) {
        return fields.stream().anyMatch(item -> item.id().equals(id));
    }

    private static Field field(List<Field> fields, String id) {
        var match = fields.stream().filter(item -> item.id().equals(id)).findFirst();
        check(match.isPresent(), "分配参数或归并字段已失效：" + id);
        return match.orElseThrow();
    }

    /** 合入旧行只会改变计量数量。另有求和字段时须新增一行，防止相等的两笔金额被当成一笔。 */
    static boolean canMergeExisting(Grouping config) {
        return config.append() && !config.lineFields().isEmpty() && !config.reductions().containsValue("SUM");
    }

    static PushOptionVO.Distribution option(ConversionSnapshot snapshot) {
        var config = snapshot.rule().grouping();
        if (config == null) {
            return null;
        }
        var target = snapshot.target();
        var params = new ArrayList<PushOptionVO.Parameter>();
        for (var id : config.parameters()) {
            if (has(target.fields(), id)) {
                params.add(parameter(field(target.fields(), id), "head"));
            }
            for (var entry : target.entries()) {
                if (has(entry.fields(), id)) {
                    params.add(parameter(field(entry.fields(), id), entry.id()));
                }
            }
        }
        return new PushOptionVO.Distribution(config.append(), canMergeExisting(config), target.version(), params);
    }

    private static PushOptionVO.Parameter parameter(Field field, String scope) {
        return new PushOptionVO.Parameter(field.id(), field.name(), field.target() != null ? "REFERENCE" : field.type(), scope);
    }

    static Split apply(int index, Part part, BillDraft draft, ConversionSnapshot snapshot, ConversionCompiler.Detail detail) {
        var config = snapshot.rule().grouping();
        check(part.parameters() != null && part.parameters().keySet().equals(Set.copyOf(config.parameters())), "请按规则填写全部分配参数");
        var header = new LinkedHashMap<>(draft.values());
        var key = detail.target().key();
        var entries = draft.entries().get(key);
        check(entries != null && entries.size() == 1, "每次分配应对应一条目标明细");
        var row = new LinkedHashMap<>(entries.getFirst());
        var head = snapshot.target().fields();
        part.parameters().forEach((id, value) -> {
            boolean isHead = has(head, id);
            var field = field(isHead ? head : detail.target().fields(), id);
            check(value != null && !value.isBlank(), "请填写分配参数：" + field.name());
            ConversionType.of(field).validate(value);
            (isHead ? header : row).put(field.key(), value);
        });
        return new Split(index, part, new BillDraft(draft.expectedOrgId(), draft.bizDate(), header, Map.of(key, List.of(row))));
    }

    static List<Group> groups(ConversionSnapshot snapshot, ConversionCompiler.Detail detail, List<Split> allocations) {
        var config = snapshot.rule().grouping();
        var fields = snapshot.target().fields();
        var result = new ArrayList<Group>();
        var byHead = allocations.stream().collect(Collectors.groupingBy(split -> keys(fields, config.headFields(), split.draft().values()), LinkedHashMap::new, Collectors.toList()));
        var entry = detail.target();
        for (var parts : byHead.values()) {
            var first = parts.getFirst().draft();
            check(parts.stream().allMatch(item -> item.draft().bizDate().equals(first.bizDate())), "分组内业务日期不一致");
            var head = reduce(config, fields, parts.stream().map(item -> item.draft().values()).toList(), null);
            Map<List<?>, List<Split>> lines = new LinkedHashMap<>();
            for (var split : parts) {
                var values = split.draft().entries().get(entry.key()).getFirst();
                List<?> keys = config.lineFields().isEmpty() ? List.of(split.index()) : keys(entry.fields(), config.lineFields(), values);
                lines.computeIfAbsent(keys, ignored -> new ArrayList<>()).add(split);
            }
            var rows = new ArrayList<Map<String, Object>>();
            for (var line : lines.values()) {
                check(line.stream().map(item -> item.part().mergeRowId()).distinct().count() == 1, "相同合行键必须指定同一目标行");
                rows.add(reduce(config, entry.fields(), line.stream().map(item -> item.draft().entries().get(entry.key()).getFirst()).toList(), detail.targetQuantity().id()));
            }
            check(rows.size() <= 100, "单组目标明细超过100行，请分次执行");
            result.add(new Group(new BillDraft(first.expectedOrgId(), first.bizDate(), head, Map.of(entry.key(), rows)), List.copyOf(lines.values())));
        }
        return List.copyOf(result);
    }

    private static List<Object> keys(List<Field> fields, List<String> ids, Map<String, Object> values) {
        return ids.stream().map(id -> {
            var field = field(fields, id);
            var value = values.get(field.key());
            check(!ConversionType.empty(value), "分组字段不能为空：" + field.name());
            return ConversionType.of(field).numeric() ? new BigDecimal(value.toString()).stripTrailingZeros() : value;
        }).toList();
    }

    private static Map<String, Object> reduce(Grouping config, List<Field> fields, List<Map<String, Object>> values, String quantity) {
        var result = new LinkedHashMap<String, Object>();
        for (var field : fields) {
            String key = field.key();
            if (values.stream().noneMatch(row -> row.containsKey(key))) {
                continue;
            }
            var all = values.stream().map(row -> row.get(key)).toList();
            String mode = field.id().equals(quantity) ? "SUM" : config.reductions().getOrDefault(field.id(), "SAME");
            var value = combine(field, mode, all);
            ConversionType.of(field).validate(value);
            result.put(key, value);
        }
        return result;
    }

    private static Object combine(Field field, String mode, List<Object> values) {
        if ("JOIN".equals(mode)) {
            return values.stream().filter(Objects::nonNull).map(Object::toString).distinct().collect(Collectors.joining("、"));
        }
        if ("FIRST".equals(mode)) {
            return values.getFirst();
        }
        if ("SAME".equals(mode)) {
            check(values.stream().allMatch(item -> same(field, values.getFirst(), item)), "合并字段不一致，请调整分组或归并方式：" + field.name());
            return values.getFirst();
        }
        check(values.stream().noneMatch(Objects::isNull), "数值归并不能包含空值：" + field.name());
        return values.stream().map(item -> new BigDecimal(item.toString())).reduce(switch (mode) {
            case "SUM" -> BigDecimal::add;
            case "MIN" -> BigDecimal::min;
            default -> BigDecimal::max;
        }).orElseThrow().stripTrailingZeros().toPlainString();
    }

    static boolean same(Field field, Object left, Object right) {
        if (left == null || right == null) {
            return left == right;
        }
        if (ConversionType.of(field).numeric()) {
            return new BigDecimal(left.toString()).compareTo(new BigDecimal(right.toString())) == 0;
        }
        return left.equals(right);
    }
}
