package sm.domain.sys.base.billdesign.service;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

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
            // 新行默认值和清空动作只读取已还原的来源，不能间接带入另一隐藏字段的临时输入。
            if (previous == null && rules.defaultFieldId() != null) {
                restoreHidden(entity, find(entity, rules.defaultFieldId()), values, null, context, resolved);
            }
            for (String triggerId : context.clearTriggers().getOrDefault(field.id(), Set.of())) {
                restoreHidden(entity, find(entity, triggerId), values, previous, context, resolved);
            }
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
        String violation = violation(entity, field, values, submit, ignored -> true);
        check(violation == null, violation);
    }

    /** 已有行不会再补默认值。升级时仅比较用户已无法修改的值，以及不依赖可编辑字段的限制。 */
    static boolean blocksUpgrade(Section entity, Field field, Map<String, Object> values, boolean submit, Set<String> locked) {
        Object value = normal(field, values.get(field.key()));
        return value != null && !BillValues.valid(field, value, submit ? null : value) || violation(entity, field, values, submit, locked::contains) != null;
    }

    /** 运行命令校验全部输入，发布预检只考虑无法通过编辑解除的条件。 */
    private static String violation(Section entity, Field field, Map<String, Object> values, boolean submit, Predicate<String> fixed) {
        Object value = values.get(field.key());
        var rules = field.rules();
        boolean required = BillFieldChecks.needsValue(field, submit) || rules != null && applies(entity, values, rules.requiredWhen(), fixed);
        if (required && BillValues.empty(value)) {
            return field.name() + "必填";
        }
        if (rules != null && value instanceof String text && (rules.visibleWhen() == null || applies(entity, values, rules.visibleWhen(), fixed))) {
            Object min = rules.minFieldId() == null ? rules.min() : values.get(find(entity, rules.minFieldId()).key());
            Object max = rules.maxFieldId() == null ? rules.max() : values.get(find(entity, rules.maxFieldId()).key());
            if (min != null && (rules.minFieldId() == null || fixed.test(rules.minFieldId())) && BillValues.compare(field, text, (String) min) < 0) {
                return field.name() + "不能小于" + min;
            }
            if (max != null && (rules.maxFieldId() == null || fixed.test(rules.maxFieldId())) && BillValues.compare(field, text, (String) max) > 0) {
                return field.name() + "不能大于" + max;
            }
        }
        return null;
    }

    /** 逐轮排除可编辑或能借助可编辑字段解锁的候选。这样两个条件互相锁住时不会误认为可以编辑。 */
    static Set<String> lockedFields(Section entity, Collection<Field> candidates, Map<String, Object> values) {
        Set<String> locked = new HashSet<>();
        candidates.forEach(field -> locked.add(field.id()));
        boolean changed;
        do {
            changed = false;
            for (var field : candidates) {
                var rules = field.rules();
                var visible = rules.visibleWhen();
                if (locked.contains(field.id()) && !readOnly(entity, values, rules, locked::contains)
                        && !determined(entity, values, visible, locked::contains, false)) {
                    locked.remove(field.id());
                    changed = true;
                }
            }
        } while (changed);
        return locked;
    }

    private static boolean applies(Section entity, Map<String, Object> values, Condition condition, Predicate<String> fixed) {
        return determined(entity, values, condition, fixed, true);
    }

    private static boolean determined(Section entity, Map<String, Object> values, Condition condition, Predicate<String> fixed, boolean expected) {
        if (condition == null) {
            return false;
        }
        if (fixed.test(condition.fieldId())) {
            return matches(entity, values, condition) == expected;
        }
        // 保存必填的字段即使可以编辑，也不能靠清空它来解除限制。仅提交必填仍允许分步暂存。
        return (expected ? "NOT_EMPTY" : "EMPTY").equals(condition.operator()) && BillFieldChecks.needsValue(find(entity, condition.fieldId()), false);
    }

    private static boolean readOnly(Section entity, Map<String, Object> values, BillFieldRules rules, Predicate<String> fixed) {
        return Boolean.TRUE.equals(rules.readOnly()) || Boolean.TRUE.equals(rules.hidden()) || applies(entity, values, rules.readOnlyWhen(), fixed);
    }

    private static boolean readOnly(Section entity, Map<String, Object> values, BillFieldRules rules) {
        return readOnly(entity, values, rules, ignored -> true);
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
        // 表单将全空白文本按空值提交。与显隐、必填共用空值语义，保留有内容文本的前后空格。
        if ("TEXT".equals(field.type()) && BillValues.empty(left) && BillValues.empty(right)) {
            return true;
        }
        if (left instanceof String first && right instanceof String second && ("DECIMAL".equals(field.type()) || "INTEGER".equals(field.type()))) {
            return BillValues.compare(field, first, second) == 0;
        }
        return Objects.equals(left, right);
    }
}
