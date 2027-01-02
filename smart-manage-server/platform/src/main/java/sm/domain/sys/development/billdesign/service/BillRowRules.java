package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Condition;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;
import sm.system.time.BusinessTime;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillFieldChecks.find;
import static sm.domain.sys.development.billdesign.service.BillFieldChecks.multiple;

/** 同一行的初始化和字段联动。新增使用当前上下文，修改读取持锁的原行，分录不跨行取值。 */
final class BillRowRules {
    record Context(long userId, long orgId, LocalDate date, boolean submit, Map<String, Set<String>> clearTriggers) {
    }

    private BillRowRules() {
    }

    static Map<String, Object> prepare(Section entity, Map<String, Object> input, Map<String, Object> previous, Context context) {
        return prepare(entity, input, previous, context, false);
    }

    static Map<String, Object> prepare(Section entity, Map<String, Object> input, Map<String, Object> previous, Context context, boolean computed) {
        if (computed) {
            // 计算字段可能是旧显隐、默认值或只读的上游。这里只核对外部输入，后续按跨实体计划执行。
            return inputs(entity, input, previous, context, true);
        }
        var values = effective(entity, input, previous, context);
        for (var field : entity.fields()) {
            var rules = field.rules();
            if (rules != null && rules.sumFieldId() == null && readOnly(entity, values, rules)) {
                check(!changed(entity, field, values, previous, context), field.name() + "当前隐藏或只读，不能修改");
            }
            constraints(entity, field, values, context.submit());
        }
        return values;
    }

    /** 取值和写入共用相同的行上下文。先补齐普通默认值并恢复隐藏输入，再读取引用标识和过滤来源。 */
    static Map<String, Object> effective(Section entity, Map<String, Object> input, Map<String, Object> previous, Context context) {
        var values = inputs(entity, input, previous, context, false);
        var resolved = new HashSet<String>();
        for (var field : entity.fields()) {
            resolve(entity, field, values, previous, context, resolved);
        }
        check(values.size() == entity.fields().size(), "包含未知字段");
        return values;
    }

    private static Map<String, Object> inputs(Section entity, Map<String, Object> input, Map<String, Object> previous, Context context, boolean computed) {
        check(input != null && input.size() <= entity.fields().size(), "请提交完整的" + entity.name() + "字段");
        var values = new LinkedHashMap<>(input);
        for (var field : entity.fields()) {
            if (!values.containsKey(field.key())) {
                // 只有新增且配置了来源时才补默认值，主动传 null 表示清空。
                var rules = field.rules();
                check(previous == null && rules != null && (rules.defaultValue() != null || rules.defaultSource() != null), "缺少字段：" + field.name());
                // 同行默认值要等来源完成显隐还原。过早复制会把已隐藏的引用属性留在下游字段中。
                if ("FIELD".equals(rules.defaultSource()) || computed && "REFERENCE".equals(rules.defaultSource())) {
                    continue;
                }
                values.put(field.key(), initial(entity, field, values, context));
            }
            Object value = normal(field, values.get(field.key()));
            // 一个引用可同时带出显示条件和条件字段。新行先确认值的形态，待条件确定后只校验最终使用的属性。
            if (previous == null && field.rules() != null && field.rules().visibleWhen() != null && "REFERENCE".equals(field.rules().defaultSource())) {
                check(value == null || value instanceof String || value instanceof Boolean, field.name() + "的引用属性值类型不正确");
            } else {
                validateValue(field, value, previous == null || context.submit() ? null : previous.get(field.key()));
            }
            if (value instanceof List<?> items) {
                value = List.copyOf(items);
            }
            values.put(field.key(), value);
        }
        if (computed) {
            var keys = entity.fields().stream().map(Field::key).collect(java.util.stream.Collectors.toSet());
            check(keys.containsAll(values.keySet()), "包含未知字段");
        }
        return values;
    }

    /** 上游字段已按依赖顺序确定。对旧定义复用同一套原值恢复和只读校验。 */
    static void settle(Section entity, Field field, Map<String, Object> values, Map<String, Object> previous, Context context) {
        resolve(entity, field, values, previous, context, new HashSet<>());
        var rules = field.rules();
        if (rules != null && readOnly(entity, values, rules)) {
            check(!changed(entity, field, values, previous, context), field.name() + "当前隐藏或只读，不能修改");
        }
    }

    private static void validateValue(Field field, Object value, Object retained) {
        if ("TEXT".equals(field.type()) && value instanceof String text && !text.contains("\0")) {
            String issue = BillValues.textLengthIssue(field, text);
            check(issue == null, issue);
            return;
        }
        check(value == null || BillValues.valid(field, value, retained), field.name() + "的值、类型或选择数量不符合定义");
    }

    /** 按依赖顺序补齐同行取值并还原隐藏输入。显式空值已在行内，不能再次带出。 */
    private static void resolve(Section entity, Field field, Map<String, Object> values, Map<String, Object> previous, Context context, Set<String> resolved) {
        var rules = field.rules();
        if (rules == null || !resolved.add(field.id())) {
            return;
        }
        if (!values.containsKey(field.key())) {
            var source = find(entity, rules.defaultFieldId());
            resolve(entity, source, values, previous, context, resolved);
            Object copied = normal(field, values.get(source.key()));
            validateValue(field, copied, null);
            values.put(field.key(), copied);
        }
        if (rules.visibleWhen() == null) {
            return;
        }
        resolve(entity, find(entity, rules.visibleWhen().fieldId()), values, previous, context, resolved);
        if (rules.sumFieldId() == null && !matches(entity, values, rules.visibleWhen())) {
            // 新行默认值和清空动作只读取已还原的来源，不能间接带入另一隐藏字段的临时输入。
            if (previous == null && rules.defaultFieldId() != null && !"REFERENCE".equals(rules.defaultSource())) {
                resolve(entity, find(entity, rules.defaultFieldId()), values, null, context, resolved);
            }
            for (String triggerId : context.clearTriggers().getOrDefault(field.id(), Set.of())) {
                resolve(entity, find(entity, triggerId), values, previous, context, resolved);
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
        } else if (previous == null && "REFERENCE".equals(rules.defaultSource())) {
            validateValue(field, values.get(field.key()), null);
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

    static boolean changed(Section entity, Field field, Map<String, Object> values, Map<String, Object> previous, Context context) {
        Object original = previous == null ? initial(entity, field, values, context) : previous.get(field.key());
        return !equal(field, values.get(field.key()), normal(field, original));
    }

    static Object carried(Field field, String value) {
        if (value != null && "BOOLEAN".equals(field.type())) {
            check("true".equals(value) || "false".equals(value), field.name() + "引用布尔值不正确");
            return Boolean.valueOf(value);
        }
        return normal(field, value);
    }

    static Object normal(Field field, Object value) {
        // 入口可能是 ISO 文本的引用、公式或下推。规范为页面值，无法解析时留给字段校验报告。
        if ("DATETIME".equals(field.type()) && value instanceof String text) {
            try {
                return BusinessTime.format(BusinessTime.parse(text));
            } catch (DateTimeParseException invalid) {
                return value;
            }
        }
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
            // 动态界限可能来自当前人员无权读取的字段。错误只说明比较对象，固定界限仍展示设计值。
            var lower = rules.minFieldId() == null ? null : find(entity, rules.minFieldId());
            var upper = rules.maxFieldId() == null ? null : find(entity, rules.maxFieldId());
            Object min = lower == null ? rules.min() : values.get(lower.key());
            Object max = upper == null ? rules.max() : values.get(upper.key());
            if (min != null && (lower == null || fixed.test(lower.id())) && BillValues.compare(field, text, (String) min) < 0) {
                return field.name() + "不能小于" + (lower == null ? min : lower.name());
            }
            if (max != null && (upper == null || fixed.test(upper.id())) && BillValues.compare(field, text, (String) max) > 0) {
                return field.name() + "不能大于" + (upper == null ? max : upper.name());
            }
        }
        return null;
    }

    /** 逐轮排除可编辑或能借助可编辑字段解锁的候选。这样两个条件互相锁住时不会误认为可以编辑。 */
    static Set<String> lockedFields(Section entity, Collection<Field> candidates, Map<String, Object> values, Set<String> fixed, Map<String, List<BillRuleForm>> guards) {
        Set<String> locked = new HashSet<>(fixed);
        candidates.forEach(field -> locked.add(field.id()));
        boolean changed;
        do {
            changed = false;
            for (var field : candidates) {
                var rules = field.rules();
                // 本人及生成时冻结的单头字段即便没有只读规则，也不能靠修改条件字段解锁。
                if (!locked.contains(field.id()) || fixed.contains(field.id())) {
                    continue;
                }
                if (rules != null && (readOnly(entity, values, rules, locked::contains)
                        || determined(entity, values, rules.visibleWhen(), locked::contains, false))) {
                    continue;
                }
                boolean blocked = guards.getOrDefault(field.id(), List.of()).stream()
                        .anyMatch(rule -> ("HIDE".equals(rule.action()) || "LOCK".equals(rule.action())) && fixedMatch(entity, rule, values, locked));
                if (!blocked) {
                    locked.remove(field.id());
                    changed = true;
                }
            }
        } while (changed);
        return locked;
    }

    /** 只判定由本行不可编辑值决定的条件。可改来源、跨行数据或外部引用属性不能按当前值永久锁死。 */
    static boolean fixedMatch(Section entity, BillRuleForm rule, Map<String, Object> values, Set<String> locked) {
        if (rule.conditions().isEmpty()) {
            return true;
        }
        boolean any = "ANY".equals(rule.match());
        for (var test : rule.conditions()) {
            boolean matched = false;
            if (test.property() == null && locked.contains(test.fieldId()) && (test.otherId() == null || locked.contains(test.otherId()))) {
                var left = find(entity, test.fieldId());
                Object right = test.otherId() == null ? test.literal() : values.get(find(entity, test.otherId()).key());
                matched = BillRulePlan.matches(test, left, left.type(), values.get(left.key()), right);
            }
            if (matched == any) {
                return any;
            }
        }
        return !any;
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

    static boolean matches(Section entity, Map<String, Object> values, Condition condition) {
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

    static boolean equal(Field field, Object left, Object right) {
        // 表单将全空白文本按空值提交。与显隐、必填共用空值语义，保留有内容文本的前后空格。
        if ("TEXT".equals(field.type()) && BillValues.empty(left) && BillValues.empty(right)) {
            return true;
        }
        if (left instanceof String first && right instanceof String second && ("DECIMAL".equals(field.type()) || "INTEGER".equals(field.type()) || "DATETIME".equals(field.type()))) {
            return BillValues.compare(field, first, second) == 0;
        }
        return Objects.equals(left, right);
    }
}
