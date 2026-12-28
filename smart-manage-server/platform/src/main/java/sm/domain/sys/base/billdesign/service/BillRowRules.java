package sm.domain.sys.base.billdesign.service;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.base.billdesign.model.form.BillFieldRules;
import sm.domain.sys.base.billdesign.model.form.BillFieldRules.Condition;

import static sm.domain.sys.base.billdesign.service.BillChecks.check;
import static sm.domain.sys.base.billdesign.service.BillFieldChecks.find;
import static sm.domain.sys.base.billdesign.service.BillFieldChecks.multiple;

/** 同一行的初始化和字段联动。新增使用当前上下文，修改读取持锁的原行，分录不跨行取值。 */
final class BillRowRules {
    record Context(long userId, long orgId, LocalDate date, boolean submit, Map<String, Set<String>> clearTriggers) {
    }

    private BillRowRules() {
    }

    static Map<String, Object> prepare(Section entity, Map<String, Object> input, Map<String, Object> previous, Context context, Map<String, Object> sums) {
        check(input != null && input.size() <= entity.fields().size(), "请提交完整的" + entity.name() + "字段");
        var values = new LinkedHashMap<>(input);
        // 合计始终由服务器写回，不采信页面提交的合计数。
        values.putAll(sums);
        for (var field : entity.fields()) {
            if (!values.containsKey(field.key())) {
                // 只有新增且配置了来源时才补默认值，主动传 null 表示清空。
                var rules = field.rules();
                check(previous == null && rules != null && (rules.defaultValue() != null || rules.defaultSource() != null), "缺少字段：" + field.name());
                values.put(field.key(), initial(entity, field, values, context));
            }
            Object value = normal(field, values.get(field.key()));
            check(value == null || BillValues.valid(field, value, previous == null || context.submit() ? null : previous.get(field.key())), field.name() + "的值、类型或选择数量不符合定义");
            if (value instanceof List<?> items) {
                value = List.copyOf(items);
            }
            values.put(field.key(), value);
        }
        check(values.size() == entity.fields().size(), "包含未知字段");
        var resolved = new HashSet<String>();
        for (var field : entity.fields()) {
            restoreHidden(entity, field, values, previous, context, resolved);
        }
        for (var field : entity.fields()) {
            var rules = field.rules();
            if (rules != null && rules.sumFieldId() == null && readOnly(entity, values, rules)) {
                check(!changed(entity, field, values, previous, context), field.name() + "当前隐藏或只读，不能修改");
            }
            constraints(entity, field, values, context.submit());
        }
        return values;
    }

    /** 例如往返改为单程时，页面可能仍带有刚编辑的返程日期。按显示条件依赖顺序还原旧值，不写入这次隐藏后的输入。 */
    private static void restoreHidden(Section entity, Field field, Map<String, Object> values, Map<String, Object> previous, Context context, Set<String> resolved) {
        var rules = field.rules();
        if (rules == null || rules.visibleWhen() == null || !resolved.add(field.id())) {
            return;
        }
        restoreHidden(entity, find(entity, rules.visibleWhen().fieldId()), values, previous, context, resolved);
        if (rules.sumFieldId() == null && !matches(entity, values, rules.visibleWhen())) {
            // 隐藏本身不清值。只有同一行的显式清空动作确实被触发时，才接受页面提交的空值。
            if (BillValues.empty(values.get(field.key())) && clearTriggered(entity, field, values, previous, context)) {
                values.put(field.key(), normal(field, null));
                return;
            }
            Object original = previous == null ? initial(entity, field, values, context) : previous.get(field.key());
            Object restored = normal(field, original);
            check(restored == null || BillValues.valid(field, restored, context.submit() ? null : restored), field.name() + "的保留值无效");
            values.put(field.key(), restored);
        }
    }

    private static boolean clearTriggered(Section entity, Field target, Map<String, Object> values, Map<String, Object> previous, Context context) {
        for (String triggerId : context.clearTriggers().getOrDefault(target.id(), Set.of())) {
            var trigger = find(entity, triggerId);
            var rules = trigger.rules();
            if (rules != null && (rules.sumFieldId() != null || readOnly(entity, values, rules) || rules.visibleWhen() != null && !matches(entity, values, rules.visibleWhen()))) {
                continue;
            }
            if (changed(entity, trigger, values, previous, context)) {
                return true;
            }
        }
        return false;
    }

    private static boolean changed(Section entity, Field field, Map<String, Object> values, Map<String, Object> previous, Context context) {
        Object original = previous == null ? initial(entity, field, values, context) : previous.get(field.key());
        return !equal(field, values.get(field.key()), normal(field, original));
    }

    private static Object normal(Field field, Object value) {
        return value == null && multiple(field) ? List.of() : value;
    }

    private static Object initial(Section entity, Field field, Map<String, Object> values, Context context) {
        var rules = field.rules();
        if (rules == null) {
            return null;
        }
        return switch (Objects.requireNonNullElse(rules.defaultSource(), "FIXED")) {
            case "USER" -> Long.toString(context.userId());
            case "ORG" -> Long.toString(context.orgId());
            case "BIZ_DATE" -> context.date().toString();
            case "FIELD" -> {
                Field source = find(entity, rules.defaultFieldId());
                yield values.containsKey(source.key()) ? values.get(source.key()) : initial(entity, source, values, context);
            }
            default -> rules.defaultValue();
        };
    }

    static void verify(Section entity, Map<String, Object> values, boolean submit) {
        // 首轮已比对停用项与原行，插件的新返回值还会单独执行有效选项校验。
        for (var field : entity.fields()) {
            Object value = values.get(field.key());
            check(value == null && !multiple(field) || BillValues.valid(field, value, submit ? null : value), field.name() + "的类型、长度或精度不符合定义");
        }
        for (var field : entity.fields()) {
            constraints(entity, field, values, submit);
        }
    }

    private static void constraints(Section entity, Field field, Map<String, Object> values, boolean submit) {
        Object value = values.get(field.key());
        var rules = field.rules();
        boolean required = Boolean.TRUE.equals(field.required()) || rules != null && (submit && Boolean.TRUE.equals(rules.submitRequired())
                || matches(entity, values, rules.requiredWhen()));
        check(!required || !BillValues.empty(value), field.name() + "必填");
        if (rules != null && value instanceof String text && (rules.visibleWhen() == null || matches(entity, values, rules.visibleWhen()))) {
            Object min = rules.minFieldId() == null ? rules.min() : values.get(find(entity, rules.minFieldId()).key());
            Object max = rules.maxFieldId() == null ? rules.max() : values.get(find(entity, rules.maxFieldId()).key());
            check(min == null || BillValues.compare(field, text, (String) min) >= 0, field.name() + "不能小于" + min);
            check(max == null || BillValues.compare(field, text, (String) max) <= 0, field.name() + "不能大于" + max);
        }
    }

    private static boolean readOnly(Section entity, Map<String, Object> values, BillFieldRules rules) {
        return Boolean.TRUE.equals(rules.readOnly()) || Boolean.TRUE.equals(rules.hidden()) || matches(entity, values, rules.readOnlyWhen());
    }

    private static boolean matches(Section entity, Map<String, Object> values, Condition condition) {
        if (condition == null) {
            return false;
        }
        var source = find(entity, condition.fieldId());
        Object value = values.get(source.key());
        return switch (condition.operator()) {
            case "EMPTY" -> BillValues.empty(value);
            case "NOT_EMPTY" -> !BillValues.empty(value);
            case "EQ" -> equal(source, value, condition.value());
            case "NE" -> !equal(source, value, condition.value());
            case "CONTAINS" -> value instanceof List<?> items ? items.contains(condition.value()) : value instanceof String text && text.contains((String) condition.value());
            default -> throw new IllegalArgumentException("不支持的字段条件");
        };
    }

    private static boolean equal(Field field, Object left, Object right) {
        if (left instanceof String first && right instanceof String second && ("DECIMAL".equals(field.type()) || "INTEGER".equals(field.type()))) {
            return BillValues.compare(field, first, second) == 0;
        }
        return Objects.equals(left, right);
    }
}
