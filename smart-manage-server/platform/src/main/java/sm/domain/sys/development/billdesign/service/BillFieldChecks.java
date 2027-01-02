package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Condition;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 发布前检查字段自身契约与所有跨字段依赖。字段间只传递稳定标识，不允许表达式、列名或脚本。 */
final class BillFieldChecks {
    static final int MAX_CHOICES = 100;

    private BillFieldChecks() {
    }

    /** 草稿允许暂未完成配置，但枚举和规则载荷必须仍能由设计器安全读取。 */
    static void draft(Field field) {
        if (field.objectRef() != null) {
            check(field.objectRef().properties().size() <= 20, field.name() + "最多选择20项引用属性");
        }
        var options = field.options();
        check(options == null || options.size() <= 500 && options.stream().allMatch(Objects::nonNull), field.name() + "的枚举项结构无效或数量过多");
        var rules = field.rules();
        if (rules != null) {
            BillSelectionPlan.structure(field);
            Object value = rules.defaultValue();
            check(scalar(value) || value instanceof List<?> values && values.size() <= MAX_CHOICES && values.stream().allMatch(String.class::isInstance), field.name() + "的默认值格式无效");
            for (var condition : new Condition[]{rules.visibleWhen(), rules.requiredWhen(), rules.readOnlyWhen()}) {
                check(condition == null || scalar(condition.value()), field.name() + "的条件值格式无效");
            }
        }
    }

    private static boolean scalar(Object value) {
        return value == null || value instanceof Boolean || value instanceof String;
    }

    static void publish(BillDefinitionForm model) {
        for (var entity : model.entities()) {
            for (var field : entity.fields()) {
                choices(field);
                reference(field);
            }
            for (var field : entity.fields()) {
                if (field.rules() != null) {
                    rules(model, entity, field, field.rules());
                }
            }
            BillReferenceDefaults.validateDependencies(entity);
        }
    }

    static boolean multiple(Field field) {
        return "MULTI_ENUM".equals(field.type()) || "MULTI_REFERENCE".equals(field.type());
    }

    static boolean choice(Field field) {
        return "ENUM".equals(field.type()) || "MULTI_ENUM".equals(field.type());
    }

    /** 同行默认值和赋值插件传递业务值。引用 ID 只能在同一目标对象的字段间复制。 */
    static boolean sameKind(Field field, Field other) {
        return field.type().equals(other.type()) && Objects.equals(field.target(), other.target())
                && Objects.equals(field.category(), other.category()) && Objects.equals(BillObjectRefChecks.objectKey(field), BillObjectRefChecks.objectKey(other));
    }

    static Field find(Section entity, String id) {
        return entity.fields().stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, entity.name() + "的字段依赖无效：" + id));
    }

    private static void choices(Field field) {
        if (!choice(field)) {
            check(field.options() == null || field.options().isEmpty(), field.name() + "不是枚举字段");
            return;
        }
        var options = field.options();
        check(options != null && !options.isEmpty() && options.size() <= 500, field.name() + "请填写1至500个枚举项");
        var seen = new HashSet<String>();
        for (var option : options) {
            check(option != null && text(option.label(), 100) && text(option.value(), 80) && option.value().strip().equals(option.value())
                    && BillChecks.safeKey(option.value()) && seen.add(option.value()), field.name() + "的枚举项缺少名称、值无效或重复");
        }
        check(options.stream().anyMatch(item -> !Boolean.TRUE.equals(item.disabled())), field.name() + "至少需要一个启用的枚举项");
    }

    private static boolean text(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit && !value.contains("\0");
    }

    private static void reference(Field field) {
        BillObjectRefChecks.shape(field);
        if ("REFERENCE".equals(field.type()) || "MULTI_REFERENCE".equals(field.type())) {
            check(field.target() != null && BillReferenceSource.supports(field.target()), field.name() + "请选择已公开的引用目标");
        } else {
            check(field.target() == null, field.name() + "不支持指定其他引用目标");
        }
        if ("BASIC".equals(BillReferenceSource.target(field))) {
            check(text(field.category(), 100), "请为" + field.name() + "选择基础资料分类");
        }
    }

    private static void rules(BillDefinitionForm model, Section entity, Field field, BillFieldRules rules) {
        String label = field.name();
        BillSelectionPlan.validate(model, entity, field);
        check("REFERENCE".equals(rules.defaultSource()) == (rules.referenceProperty() != null), label + "的引用取值来源冲突");
        if (rules.minLength() != null) {
            check("TEXT".equals(field.type()) && rules.minLength() >= 0 && rules.minLength() <= Objects.requireNonNullElse(field.maxLength(), 255), label + "的文本最小长度无效");
        }
        if (rules.minCount() != null || rules.maxCount() != null) {
            int min = Objects.requireNonNullElse(rules.minCount(), 0);
            int max = Objects.requireNonNullElse(rules.maxCount(), MAX_CHOICES);
            check(multiple(field) && min >= 0 && max >= 1 && max <= MAX_CHOICES && min <= max, label + "的选择数量范围无效");
            if (choice(field)) {
                check(min <= field.options().stream().filter(item -> !Boolean.TRUE.equals(item.disabled())).count(), label + "的最少选择数量超过可选项数");
            }
        }
        bound(entity, field, rules.min(), rules.minFieldId());
        bound(entity, field, rules.max(), rules.maxFieldId());
        if (rules.min() != null && rules.max() != null) {
            check(BillValues.compare(field, rules.min(), rules.max()) <= 0, label + "的下限不能大于上限");
        }
        condition(entity, field, rules.visibleWhen());
        if (rules.visibleWhen() != null) {
            var visited = new HashSet<String>();
            var source = field;
            while (source.rules() != null && source.rules().visibleWhen() != null) {
                check(visited.add(source.id()), field.name() + "的显示条件存在循环依赖");
                source = find(entity, source.rules().visibleWhen().fieldId());
            }
        }
        condition(entity, field, rules.requiredWhen());
        condition(entity, field, rules.readOnlyWhen());
        if (rules.display() != null || rules.filter() != null) {
            check(BillReferenceSource.target(field) != null, label + "不是引用字段");
            check(rules.display() == null || Set.of("name", "number", "both").contains(rules.display()), label + "的引用显示方式无效");
            if (rules.filter() != null) {
                filter(entity, field, rules.filter());
            }
        }
        if (rules.sumFieldId() != null) {
            check("head".equals(entity.key()) && Set.of("INTEGER", "DECIMAL").contains(field.type())
                    && model.entities().stream().skip(1).flatMap(item -> item.fields().stream()).anyMatch(item -> item.id().equals(rules.sumFieldId())
                            && item.type().equals(field.type())),
                    label + "的合计来源必须是同类型分录数值字段");
            check(rules.defaultFieldId() == null && rules.defaultSource() == null && rules.defaultValue() == null, label + "合计字段不能再配置默认值");
        } else {
            defaults(model, entity, field, rules);
        }
    }

    private static void defaults(BillDefinitionForm model, Section entity, Field field, BillFieldRules rules) {
        String source = Objects.requireNonNullElse(rules.defaultSource(), "FIXED");
        check(("FIXED".equals(source) || rules.defaultValue() == null) && (Set.of("FIELD", "REFERENCE").contains(source) == (rules.defaultFieldId() != null)), field.name() + "的默认值来源冲突");
        boolean valid = switch (source) {
            case "USER", "ORG" -> source.equals(BillReferenceSource.target(field)) && !multiple(field);
            case "BIZ_DATE" -> "DATE".equals(field.type());
            case "REFERENCE" -> BillObjectRefChecks.defaultValue(model, entity, field);
            case "FIELD" -> {
                Field other = find(entity, rules.defaultFieldId());
                if (choice(field) && field.type().equals(other.type())) {
                    // 同行默认值传递业务编码。标签、显示顺序可以不同，目标必须能接收来源的每个启用值。
                    var accepted = enabledValues(field);
                    check(accepted.containsAll(enabledValues(other)), field.name() + "的启用枚举项必须包含默认来源“" + other.name() + "”的全部启用编码");
                }
                yield sameKind(field, other);
            }
            case "FIXED" -> true;
            default -> false;
        };
        check(valid, field.name() + "的默认值与字段类型或范围不匹配");
        boolean required = needsValue(field, true);
        boolean requiredOnlyWhenVisible = !required && Objects.equals(rules.visibleWhen(), rules.requiredWhen());
        boolean locked = Boolean.TRUE.equals(rules.readOnly()) || Boolean.TRUE.equals(rules.hidden()) || rules.visibleWhen() != null && !requiredOnlyWhenVisible;
        var origin = fixedOrigin(entity, field, locked);
        if (origin == null) {
            return;
        }
        Object value = origin.defaultValue();
        check(value == null || BillValues.valid(field, value), field.name() + "的默认值与字段类型、范围或选择数量不匹配");
        if (value instanceof String text) {
            check((rules.min() == null || BillValues.compare(field, text, rules.min()) >= 0) && (rules.max() == null || BillValues.compare(field, text, rules.max()) <= 0), field.name() + "的默认值超出范围");
        }
        if (locked && (required || rules.requiredWhen() != null)) {
            check(!BillValues.empty(value), field.name() + "可能隐藏或只读，必填时需提供有效默认值");
        }
    }

    /** 追溯同行默认来源并检查循环。仅全链不可编辑时，来源的固定值才是目标唯一可用的值。 */
    private static BillFieldRules fixedOrigin(Section entity, Field field, boolean locked) {
        Field current = field;
        var seen = new HashSet<String>();
        boolean fixed = true;
        while (current.rules() != null && current.rules().defaultFieldId() != null) {
            check(seen.add(current.id()), field.name() + "的默认值存在循环依赖");
            // 引用属性读取的是目标记录，不应将其引用 ID 当作普通字段的固定默认值。
            if ("REFERENCE".equals(current.rules().defaultSource())) {
                return null;
            }
            current = find(entity, current.rules().defaultFieldId());
            var rules = current.rules();
            fixed &= locked && rules != null && (Boolean.TRUE.equals(rules.hidden()) || Boolean.TRUE.equals(rules.readOnly()));
        }
        var origin = current.rules();
        return fixed && origin != null && origin.sumFieldId() == null && (origin.defaultSource() == null || "FIXED".equals(origin.defaultSource())) ? origin : null;
    }

    /** 只能冻结允许接收下推值的字段。系统合计与只读累计值在后续补录、反写时仍会变化。 */
    static boolean acceptsDraftValue(Field field) {
        var rules = field.rules();
        return rules == null || rules.sumFieldId() == null && !Boolean.TRUE.equals(rules.hidden()) && !Boolean.TRUE.equals(rules.readOnly());
    }

    static boolean needsValue(Field field, boolean submit) {
        var rules = field.rules();
        return Boolean.TRUE.equals(field.required()) || rules != null && (submit && Boolean.TRUE.equals(rules.submitRequired()) || Objects.requireNonNullElse(rules.minCount(), 0) > 0);
    }

    private static Set<String> enabledValues(Field field) {
        var values = new HashSet<String>();
        for (var option : field.options()) {
            if (!Boolean.TRUE.equals(option.disabled())) {
                values.add(option.value());
            }
        }
        return values;
    }

    private static void bound(Section entity, Field field, String bound, String fromId) {
        if (bound == null && fromId == null) {
            return;
        }
        check(Set.of("INTEGER", "DECIMAL", "DATE", "DATETIME").contains(field.type()), field.name() + "不支持上下限");
        if (fromId == null) {
            check(BillValues.valid(field, bound), field.name() + "的上下限值无效");
        } else {
            check(bound == null && !fromId.equals(field.id()) && field.type().equals(find(entity, fromId).type()), field.name() + "的上下限来源必须为其他同类型字段");
        }
    }

    private static void condition(Section entity, Field field, Condition condition) {
        if (condition == null) {
            return;
        }
        check(!field.id().equals(condition.fieldId()), field.name() + "的条件不能引用自身");
        condition(entity, field.name(), condition);
    }

    static void condition(Section entity, String name, Condition condition) {
        var source = find(entity, condition.fieldId());
        check(condition.operator() != null, name + "的条件缺少运算符");
        boolean valid = switch (condition.operator()) {
            case "EMPTY", "NOT_EMPTY" -> condition.value() == null;
            case "EQ", "NE" -> !multiple(source) && BillValues.valid(source, condition.value());
            case "CONTAINS" -> condition.value() instanceof String value && (multiple(source)
                    ? BillValues.member(source, value, false)
                    : "TEXT".equals(source.type()) && text(value, Objects.requireNonNullElse(source.maxLength(), 255)));
            default -> false;
        };
        check(valid, name + "的条件与来源字段不匹配");
    }

    private static void filter(Section entity, Field field, Filter filter) {
        var source = filter.fieldId() == null ? null : find(entity, filter.fieldId());
        if ("member".equals(filter.attribute())) {
            check("ORG".equals(BillReferenceSource.target(field)) && "EQ".equals(filter.operator()) && filter.value() == null
                    && source != null && "USER".equals(BillReferenceSource.target(source)) && !multiple(source), field.name() + "的任职过滤必须关联单选用户");
            return;
        }
        check(BillObjectRefChecks.propertyType(field, filter.attribute()) != null && filter.operator() != null
                && Set.of("EQ", "CONTAINS", "PREFIX").contains(filter.operator()), field.name() + "引用过滤属性或运算符无效");
        check(source == null ? text(filter.value(), 255) : filter.value() == null && !source.id().equals(field.id()) && !multiple(source) && !"BOOLEAN".equals(source.type()),
                field.name() + "引用过滤应指定一个固定值或同行单值字段");
    }
}
