package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 目录展示和执行时共同使用。独立累计字段的反写不能改变其他字段的合法性或触发联动。 */
final class BillAccumulators {
    private BillAccumulators() {
    }

    static Set<String> eligible(BillDefinitionForm model) {
        var fields = model.entities().getFirst().fields();
        Set<String> candidates = new HashSet<>();
        for (var field : fields) {
            if (candidate(field)) {
                candidates.add(field.id());
            }
        }
        if (candidates.isEmpty()) {
            return candidates;
        }
        // 不能绕过依赖累计值的动态上下限、显隐、必填、引用过滤或已启用的插件。
        for (var field : fields) {
            var rules = field.rules();
            if (rules != null) {
                candidates.remove(rules.minFieldId());
                candidates.remove(rules.maxFieldId());
                candidates.remove(rules.defaultFieldId());
                candidates.removeAll(BillSelectionPlan.sources(rules.selection()));
                if (rules.filter() != null) {
                    candidates.remove(rules.filter().fieldId());
                }
                for (var condition : new BillFieldRules.Condition[]{rules.visibleWhen(), rules.requiredWhen(), rules.readOnlyWhen()}) {
                    if (condition != null) {
                        candidates.remove(condition.fieldId());
                    }
                }
            }
        }
        // 反写不会进入普通保存，不能跳过读写本累计字段的跨行规则。
        if (model.rules() != null) {
            for (var rule : model.rules()) {
                if (rule.enabled()) {
                    candidates.remove(rule.targetId());
                    rule.conditions().forEach(test -> {
                        candidates.remove(test.fieldId());
                        candidates.remove(test.otherId());
                    });
                    exclude(candidates, rule.whenTrue());
                    exclude(candidates, rule.whenFalse());
                }
            }
        }
        for (var plugin : model.plugins()) {
            if (Boolean.TRUE.equals(plugin.enabled())) {
                candidates.remove(plugin.triggerId());
                candidates.removeAll(plugin.bindings().values());
            }
        }
        return candidates;
    }

    private static void exclude(Set<String> candidates, BillRuleForm.Value value) {
        if (value != null) {
            candidates.remove(value.fieldId());
            if (value.arguments() != null) {
                value.arguments().forEach(item -> exclude(candidates, item));
            }
        }
    }

    private static boolean candidate(Field field) {
        var rules = field.rules();
        return ("INTEGER".equals(field.type()) || "DECIMAL".equals(field.type())) && rules != null
                && Boolean.TRUE.equals(rules.readOnly()) && !Boolean.TRUE.equals(rules.hidden()) && rules.sumFieldId() == null
                && rules.visibleWhen() == null && rules.requiredWhen() == null && rules.readOnlyWhen() == null
                && rules.minFieldId() == null && rules.maxFieldId() == null
                // 删除最后一张目标单时必须能够冲回零，即便初始累计值为空。
                && (rules.min() == null || new BigDecimal(rules.min()).signum() <= 0)
                && (rules.max() == null || new BigDecimal(rules.max()).signum() >= 0)
                && "FIXED".equals(Objects.requireNonNullElse(rules.defaultSource(), "FIXED"))
                && (rules.defaultValue() == null || rules.defaultValue() instanceof String value && new BigDecimal(value).signum() == 0);
    }

    static BigDecimal add(Field field, Object current, BigDecimal delta) {
        // 空值从零起算。只去掉无意义的尾零，禁止数据库按目标列的精度静默舍入。
        var total = (current == null ? BigDecimal.ZERO : new BigDecimal((String) current)).add(delta).stripTrailingZeros();
        var text = total.toPlainString();
        check(BillValues.valid(field, text), field.name() + "反写后超出字段精度或范围");
        var rules = field.rules();
        check(rules.min() == null || BillValues.compare(field, text, rules.min()) >= 0, field.name() + "反写后不能小于" + rules.min());
        check(rules.max() == null || BillValues.compare(field, text, rules.max()) <= 0, field.name() + "反写后不能大于" + rules.max());
        return total;
    }
}
