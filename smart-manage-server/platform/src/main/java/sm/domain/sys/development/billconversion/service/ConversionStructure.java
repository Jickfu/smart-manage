package sm.domain.sys.development.billconversion.service;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Endpoint;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Filter;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Probe;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Value;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 草稿可以缺项或引用已失效的标识，但结构必须能由编辑器无损地重新打开。 */
final class ConversionStructure {
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_-]{1,80}");
    private static final Pattern OBJECT_KEY = Pattern.compile("[a-z][a-z0-9_]{0,39}\\.[a-z][a-z0-9_]{0,39}\\.[a-z][a-z0-9_-]*");
    private static final Set<String> RESERVED = Set.of("__proto__", "constructor", "prototype", "toString", "toLocaleString", "valueOf",
            "hasOwnProperty", "isPrototypeOf", "propertyIsEnumerable", "__defineGetter__", "__defineSetter__", "__lookupGetter__", "__lookupSetter__");
    private static final Set<String> KINDS = Set.of("HEADER", "FIELD", "PARAMETER", "LITERAL", "NULL", "FUNCTION", "CONDITION");
    private static final Set<String> OPERATORS = Set.of("EQ", "NE", "GT", "GE", "LT", "LE", "CONTAINS", "EMPTY", "NOT_EMPTY");

    private int nodes;

    static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    void verify(ConversionRuleForm rule, List<Probe> probes) {
        check(rule != null && rule.schemaVersion() == 1, "转换规则格式版本不正确");
        endpoint(rule.source());
        endpoint(rule.target());
        check(rule.entries() != null && rule.entries().size() <= 8 && rule.mappings() != null && rule.mappings().size() <= 900, "转换规则最多允许8个分录、900个目标字段");
        check(rule.plugins() != null && rule.plugins().size() <= 64, "请核对插件清单，最多允许64项");
        check(rule.writebacks().size() <= 100, "最多允许100项累计反写");
        var grouping = rule.grouping();
        if (grouping != null) {
            check(grouping.headFields() != null && grouping.lineFields() != null && grouping.parameters() != null && grouping.reductions() != null, "请补充分组配置");
            for (var fields : List.of(grouping.headFields(), grouping.lineFields(), grouping.parameters())) {
                check(fields.size() <= 16 && fields.stream().allMatch(field -> field != null && IDENTIFIER.matcher(field).matches()) && fields.stream().distinct().count() == fields.size(), "分组和分配字段最多16个且不能重复");
            }
            check(grouping.reductions().size() <= 100 && grouping.reductions().entrySet().stream().allMatch(item -> item.getKey() != null && IDENTIFIER.matcher(item.getKey()).matches() && item.getValue() != null && Set.of("SUM", "MAX", "MIN", "FIRST", "JOIN").contains(item.getValue())), "请核对字段归并方式");
        }
        for (var item : rule.writebacks()) {
            check(item != null && optionalId(item.sourceFieldId()) && optionalId(item.targetFieldId()), "反写字段标识无效");
        }
        for (var plugin : rule.plugins()) {
            check(plugin != null && key(plugin.key()) && plugin.bindings() != null && plugin.bindings().size() <= 100, "插件参数结构无效");
            plugin.bindings().forEach((name, binding) -> check(id(name) && id(binding), "插件参数标识无效"));
        }
        value(rule.bizDate(), true, true);
        filter(rule.condition());
        for (var entry : rule.entries()) {
            check(entry != null && id(entry.targetEntryId()) && optionalId(entry.sourceEntryId()), "请核对分录标识");
            check("EACH".equals(entry.mode()) || "EMPTY".equals(entry.mode()) && entry.sourceEntryId() == null && entry.filter() == null, "仅逐行生成时允许指定源分录和过滤条件");
            check(optionalId(entry.sourceQuantityFieldId()) && optionalId(entry.targetQuantityFieldId()), "分次下推的数量字段标识无效");
            check(!entry.hasQuantityBinding() || "EACH".equals(entry.mode()) && entry.sourceEntryId() != null, "分次下推须先指定逐行关联的源分录");
            filter(entry.filter());
        }
        for (var mapping : rule.mappings()) {
            check(mapping != null && mapping.target() != null && id(mapping.target().scope()) && id(mapping.target().fieldId()), "目标字段标识不正确");
            check(mapping.onNull() == null || Set.of("ERROR", "NULL", "OMIT").contains(mapping.onNull()), "未知的空值处理方式");
            var aggregate = mapping.aggregate();
            if (aggregate != null) {
                check(optionalId(aggregate.sourceEntryId()) && aggregate.mode() != null && Set.of("COUNT", "FIRST", "SUM").contains(aggregate.mode()), "聚合方式或源分录标识错误");
                check(!aggregate.skipNull() || "SUM".equals(aggregate.mode()), "只有合计允许跳过空值");
                check(!"COUNT".equals(aggregate.mode()) || mapping.value() == null, "计数不应携带字段取值");
                filter(aggregate.filter());
            }
            value(mapping.value(), true, true);
        }
        check(probes != null && probes.size() <= 10, "临时试算项最多10项");
        for (var probe : probes) {
            check(probe != null && (probe.name() == null || text(probe.name(), 80) && !RESERVED.contains(probe.name())) && optionalId(probe.type()), "请核对临时试算项名称及类型");
            value(probe.value(), true, true);
        }
    }

    private void filter(Filter filter) {
        if (filter == null) {
            return;
        }
        check(("ALL".equals(filter.logic()) || "ANY".equals(filter.logic())) && filter.conditions() != null && filter.conditions().size() <= 20, "请选择全部或任一条件，每组最多20项");
        for (var condition : filter.conditions()) {
            check(condition != null && condition.operator() != null && OPERATORS.contains(condition.operator()), "未知的比较方式");
            check(condition.right() == null || !Set.of("EMPTY", "NOT_EMPTY").contains(condition.operator()) && literal(condition.right()), "比较值与条件不符");
            value(condition.left(), false, true);
        }
    }

    /** 首版表达式有固定文法：条件不可嵌套，函数只接受基本值。进入子节点前先检查文法。 */
    private void value(Value value, boolean allowCondition, boolean allowFunction) {
        if (value == null) {
            return;
        }
        check(++nodes <= 5000 && value.kind() != null && KINDS.contains(value.kind()), "取值方式无效或表达式总数超过5000");
        String kind = value.kind();
        check(value.key() == null || Set.of("HEADER", "PARAMETER", "FUNCTION").contains(kind) && key(value.key()), "请核对系统字段、参数或函数标识");
        if ("FIELD".equals(kind)) {
            String property = value.propertyId();
            check(optionalId(value.scope()) && optionalId(value.fieldId()) && (property == null || id(property.startsWith("field:") ? property.substring(6) : property)), "来源字段或属性标识不正确");
        } else {
            check(value.scope() == null && value.fieldId() == null && value.propertyId() == null, "仅字段取值可以携带字段标识");
        }
        check(value.literal() == null || "LITERAL".equals(kind) && literal(value.literal()), "固定值请使用文本、布尔或多选编码数组");
        if ("FUNCTION".equals(kind)) {
            check(allowFunction && value.arguments() != null && value.arguments().size() <= 16, "函数最多 16 个参数，组合计算请使用在线公式");
            value.arguments().forEach(argument -> value(argument, false, false));
        } else {
            check(value.arguments() == null && value.formula() == null, "非函数取值不能携带公式或参数列表");
        }
        if ("CONDITION".equals(kind)) {
            check(allowCondition && value.branches() != null && value.branches().size() <= 20, "最多20个条件分支，不能嵌套条件");
            for (var branch : value.branches()) {
                check(branch != null, "条件分支结构无效");
                filter(branch.condition());
                value(branch.value(), false, true);
            }
            value(value.otherwise(), false, true);
        } else {
            check(value.branches() == null && value.otherwise() == null, "非条件取值不能携带分支");
        }
    }

    private static boolean literal(Object value) {
        return value instanceof Boolean || value instanceof String scalar && text(scalar, 4000)
                || value instanceof List<?> choices && choices.size() <= 100 && choices.stream().allMatch(item -> item instanceof String code && text(code, 100));
    }

    private static boolean text(String value, int limit) {
        return value != null && !value.contains("\0") && value.codePointCount(0, value.length()) <= limit;
    }

    private static void endpoint(Endpoint endpoint) {
        check(endpoint != null && endpoint.version() > 0 && text(endpoint.objectKey(), 120) && OBJECT_KEY.matcher(endpoint.objectKey()).matches(), "请核对业务对象键和定义版本");
    }

    private static boolean id(String identifier) {
        return identifier != null && IDENTIFIER.matcher(identifier).matches() && !RESERVED.contains(identifier);
    }

    private static boolean optionalId(String identifier) {
        return identifier == null || id(identifier);
    }

    private static boolean key(String key) {
        return key != null && key.matches("[a-zA-Z][a-zA-Z0-9_.-]{0,119}") && !RESERVED.contains(key);
    }
}
