package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.ReferenceSelection;
import sm.domain.sys.development.billdesign.model.form.ReferenceSelection.Group;
import sm.domain.sys.development.billdesign.model.form.ReferenceSelection.Term;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 稳定字段路径只从当前实体和单头解析，分录之间不按下标隐式关联。 */
record BillSelectionPlan(BillDefinitionForm model, Section entity, Field field) {
    static Field source(BillDefinitionForm model, Section entity, String id) {
        return entity.fields().stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseGet(() -> BillFieldChecks.find(model.entities().getFirst(), id));
    }

    static boolean extended(BillDefinitionForm model) {
        return model.entities().stream().anyMatch(section -> section.fields().stream().anyMatch(field -> {
            var rules = field.rules();
            if (rules == null) {
                return false;
            }
            if (rules.selection() != null || rules.onlyEmpty() != null) {
                return true;
            }
            return "REFERENCE".equals(rules.defaultSource()) && ("BOOLEAN".equals(field.type()) || "ENUM".equals(field.type())
                    || section.fields().stream().noneMatch(local -> Objects.equals(local.id(), rules.defaultFieldId())));
        }));
    }

    static void validate(BillDefinitionForm model, Section entity, Field field) {
        var rules = field.rules();
        check(rules.onlyEmpty() == null || "REFERENCE".equals(rules.defaultSource()), field.name() + "仅引用带入可设置仅补空值");
        var selection = rules.selection();
        if (selection == null) {
            return;
        }
        check(BillReferenceSource.target(field) != null && rules.filter() == null, field.name() + "的引用条件冲突");
        var plan = new BillSelectionPlan(model, entity, field);
        if (Boolean.TRUE.equals(selection.applyToList())) {
            var view = model.listView();
            for (var id : sources(selection)) {
                var dependency = source(model, entity, id);
                check(view != null && (view.common().contains(id) || view.advanced().contains(id)),
                        field.name() + "同步到列表需先将" + dependency.name() + "添加到常用条件或方案查询");
                check(!Boolean.TRUE.equals(view.separateRows()) || !entity.fields().contains(dependency)
                        || entity == model.entities().getFirst() || entity.id().equals(view.detailId()),
                        field.name() + "按不同行匹配时无法确定" + dependency.name() + "所属行");
            }
        }
        walk(selection, field.name(), plan);
    }

    /** 草稿也必须可安全遍历。属性与取值类型留到发布时按完整定义检查。 */
    static void structure(Field field) {
        if (field.rules().selection() != null) {
            walk(field.rules().selection(), field.name(), null);
        }
    }

    private static void walk(ReferenceSelection selection, String label, BillSelectionPlan plan) {
        int count = 0;
        if (selection.base() != null) {
            count += validate(selection.base(), false, 1, label, plan);
        }
        if (selection.branches() != null) {
            check(selection.branches().size() <= 16, label + "最多16条过滤规则");
            for (var branch : selection.branches()) {
                check(branch != null && branch.enabled() != null && branch.name() != null && !branch.name().isBlank() && branch.name().length() <= 100 &&
                        (branch.thenGroup() != null || branch.elseGroup() != null), label + "需要规则名称和至少一个结果分支");
                count += validate(branch.when(), true, 1, label, plan);
                if (branch.thenGroup() != null) {
                    count += validate(branch.thenGroup(), false, 1, label, plan);
                }
                if (branch.elseGroup() != null) {
                    count += validate(branch.elseGroup(), false, 1, label, plan);
                }
            }
        }
        check(count > 0 && count <= 64, label + "的过滤条件须为1至64项");
    }

    private static int validate(Group group, boolean when, int depth, String label, BillSelectionPlan plan) {
        check(depth <= 4 && group != null && ("ALL".equals(group.match()) || "ANY".equals(group.match())) &&
                group.conditions() != null && (!group.conditions().isEmpty() || group.groups() != null && !group.groups().isEmpty()),
                label + "条件组不能为空且最多四层");
        int count = group.conditions().size();
        for (var term : group.conditions()) {
            check(term != null && BillChecks.safeKey(term.attribute()) && term.operator() != null && (term.fieldId() == null || BillChecks.safeKey(term.fieldId()))
                    && (term.value() == null || term.value().length() <= 255 && !term.value().contains("\0")), label + "的条件不完整");
            if (plan != null) {
                plan.validate(term, when);
            }
        }
        if (group.groups() != null) {
            for (var child : group.groups()) {
                count += validate(child, when, depth + 1, label, plan);
            }
        }
        return count;
    }

    private void validate(Term term, boolean when) {
        var left = when ? source(model, entity, term.attribute()) : field;
        String type = when ? scalar(left) : BillObjectRefChecks.propertyType(field, term.attribute());
        String label = field.name() + " / " + (when ? left.name() : term.attribute());
        check(type != null && SelectionPredicate.supports(type, term.operator()), label + "的比较方式无效");
        boolean identity = when ? BillReferenceSource.target(left) != null : "id".equals(term.attribute());
        if (identity) {
            check(Set.of("EMPTY", "NOT_EMPTY", "EQ", "NE").contains(term.operator()), label + "只能比较引用标识");
        }
        if (SelectionPredicate.unary(term.operator())) {
            check(term.fieldId() == null && term.value() == null && term.property() == null, label + "空值判断不需要比较值");
        } else if (term.fieldId() == null) {
            check(!identity && term.property() == null && SelectionPredicate.literal(type, term.value()), label + "请填写类型匹配的固定值，不能固定引用标识");
        } else {
            var right = source(model, entity, term.fieldId());
            boolean reference = BillReferenceSource.target(right) != null;
            boolean idSource = reference && (term.property() == null || "id".equals(term.property()));
            String actual = term.property() == null ? scalar(right) : BillObjectRefChecks.propertyType(right, term.property());
            check(term.value() == null && !BillFieldChecks.multiple(right) && actual != null && identity == idSource &&
                    (identity ? sameTarget(left, right) : SelectionPredicate.compatible(type, actual)), label + "的取值字段类型或引用对象不符");
        }
    }

    private static String scalar(Field source) {
        check(!BillFieldChecks.multiple(source), source.name() + "不能用多选值作为过滤来源");
        return BillReferenceSource.target(source) == null ? source.type() : "TEXT";
    }

    private static boolean sameTarget(Field left, Field right) {
        return Objects.equals(BillReferenceSource.target(left), BillReferenceSource.target(right))
                && Objects.equals(left.category(), right.category())
                && (left.objectRef() == null ? right.objectRef() == null : right.objectRef() != null && left.objectRef().objectKey().equals(right.objectRef().objectKey()));
    }

    /** 页面只需知道订阅哪些字段。分支的取值和判断留在服务端。 */
    static Map<String, Boolean> inputs(ReferenceSelection selection) {
        if (selection == null) {
            return null;
        }
        var required = new LinkedHashSet<String>();
        collect(selection.base(), false, required);
        var result = new LinkedHashMap<String, Boolean>();
        sources(selection).forEach(id -> result.put(id, required.contains(id)));
        return result;
    }

    static Set<String> sources(ReferenceSelection selection) {
        var result = new LinkedHashSet<String>();
        if (selection != null) {
            collect(selection.base(), false, result);
            if (selection.branches() != null) {
                for (var branch : selection.branches()) {
                    if (!Boolean.TRUE.equals(branch.enabled())) {
                        continue;
                    }
                    collect(branch.when(), true, result);
                    collect(branch.thenGroup(), false, result);
                    collect(branch.elseGroup(), false, result);
                }
            }
        }
        return result;
    }

    private static void collect(Group group, boolean when, Set<String> result) {
        if (group == null) {
            return;
        }
        for (var term : group.conditions()) {
            if (when) {
                result.add(term.attribute());
            }
            if (term.fieldId() != null) {
                result.add(term.fieldId());
            }
        }
        if (group.groups() != null) {
            group.groups().forEach(child -> collect(child, when, result));
        }
    }

    /** 投用检查没有单据上下文，只能用全部取值独立的基本条件断言无可用资料。 */
    SelectionPredicate fixedBase() {
        var selection = field.rules().selection();
        if (selection.base() == null || inputs(selection).containsValue(true)) {
            return null;
        }
        return bind(selection.base(), false, id -> null, (dependency, property) -> null);
    }

    static boolean readable(ReferenceSelection selection, BillReferenceTarget target) {
        if (selection == null) {
            return true;
        }
        return readable(selection.base(), target) && (selection.branches() == null || selection.branches().stream()
                .allMatch(branch -> !branch.enabled() || readable(branch.thenGroup(), target) && readable(branch.elseGroup(), target)));
    }

    private static boolean readable(Group group, BillReferenceTarget target) {
        return group == null || group.conditions().stream().allMatch(term -> target.propertyReadable(term.attribute()))
                && (group.groups() == null || group.groups().stream().allMatch(child -> readable(child, target)));
    }

    Map<String, Object> context(Map<String, Object> head, Map<String, Object> row) {
        var inputs = new LinkedHashMap<String, Object>();
        for (var id : sources(field.rules().selection())) {
            var source = source(model, entity, id);
            inputs.put(id, (entity.fields().contains(source) ? row : head).get(source.key()));
        }
        return inputs;
    }

    /** 单据只保存来源引用的 ID，无法由相同 ID 证明外部资料属性仍是当时的取值。 */
    record Bound(SelectionPredicate predicate, boolean readsCurrentProperty) {
    }

    private static boolean readsCurrentProperty(Group group) {
        return group != null && (group.conditions().stream().anyMatch(term -> term.property() != null && !"id".equals(term.property()))
                || group.groups() != null && group.groups().stream().anyMatch(BillSelectionPlan::readsCurrentProperty));
    }

    /** 右值引用属性由调用方按权限读取，浏览器不能提供属性值或运算符。 */
    Bound bind(Function<String, Object> inputs, java.util.function.BiFunction<Field, String, String> attributes) {
        var selection = field.rules().selection();
        var groups = new ArrayList<SelectionPredicate>();
        boolean live = readsCurrentProperty(selection.base());
        if (selection.base() != null) {
            groups.add(bind(selection.base(), false, inputs, attributes));
        }
        if (selection.branches() != null) {
            for (var branch : selection.branches()) {
                if (branch.enabled()) {
                    var precondition = bind(branch.when(), true, inputs, attributes);
                    var selected = precondition.test(id -> Objects.toString(inputs.apply(id), null)) ? branch.thenGroup() : branch.elseGroup();
                    live |= readsCurrentProperty(branch.when()) || readsCurrentProperty(selected);
                    if (selected != null) {
                        groups.add(bind(selected, false, inputs, attributes));
                    }
                }
            }
        }
        return new Bound(new SelectionPredicate(true, List.of(), groups), live);
    }

    private SelectionPredicate bind(Group group, boolean when, Function<String, Object> inputs, java.util.function.BiFunction<Field, String, String> attributes) {
        var tests = new ArrayList<SelectionPredicate.Test>();
        for (var term : group.conditions()) {
            var type = when ? scalar(source(model, entity, term.attribute())) : BillObjectRefChecks.propertyType(field, term.attribute());
            String value = term.value();
            if (term.fieldId() != null) {
                var other = source(model, entity, term.fieldId());
                value = term.property() == null ? Objects.toString(inputs.apply(term.fieldId()), null) : attributes.apply(other, term.property());
                check(!BillValues.empty(value), "请先填写" + field.name() + "过滤所需的" + other.name());
            }
            tests.add(new SelectionPredicate.Test(term.attribute(), type, term.operator(), value));
        }
        var groups = group.groups() == null ? List.<SelectionPredicate>of() : group.groups().stream().map(child -> bind(child, when, inputs, attributes)).toList();
        return new SelectionPredicate("ALL".equals(group.match()), tests, groups);
    }
}
