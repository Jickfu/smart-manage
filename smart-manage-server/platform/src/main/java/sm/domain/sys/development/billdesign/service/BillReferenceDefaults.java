package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm.Row;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillFieldChecks.find;

/** 建单时只为漏传的可编辑字段取一次快照。显式空值、已有行和调用方的输入映射都保持原样。 */
record BillReferenceDefaults(BillDefinitionForm model, BillRowRules.Context context, BillReferences references) {
    static void validateDependencies(Section entity) {
        sources(entity, false);
    }

    /** 过滤值和决定来源是否显示的值都可能由其他引用带出。同一来源的多个属性一起取。 */
    private static Map<Field, List<Field>> sources(Section entity, boolean initializing) {
        var result = new LinkedHashMap<Field, List<Field>>();
        var visited = new HashSet<String>();
        for (var field : entity.fields()) {
            if (field.rules() != null && (field.rules().filter() != null || "REFERENCE".equals(field.rules().defaultSource()))) {
                visit(entity, field, new HashSet<>(), visited, result, initializing);
            }
        }
        return result;
    }

    private static void visit(Section entity, Field field, Set<String> path, Set<String> visited, Map<Field, List<Field>> result, boolean initializing) {
        if (!visited.add(field.id())) {
            // 发布时单独检查显隐和取值依赖。两者交叉时可能由用户显式赋值解锁，建单只调整顺序，不额外禁止此类设计。
            check(initializing || !path.contains(field.id()), field.name() + "的引用取值和过滤条件存在循环依赖");
            return;
        }
        path.add(field.id());
        var rules = field.rules();
        if (initializing && rules != null && rules.visibleWhen() != null) {
            visit(entity, find(entity, rules.visibleWhen().fieldId()), path, visited, result, true);
        }
        if (rules != null && rules.filter() != null && rules.filter().fieldId() != null) {
            visit(entity, find(entity, rules.filter().fieldId()), path, visited, result, initializing);
        }
        if (rules != null && rules.defaultFieldId() != null) {
            // 跨实体带入由整单规则计划排序。这里仅处理同行的初始化依赖。
            if ("REFERENCE".equals(rules.defaultSource()) && entity.fields().stream().noneMatch(item -> item.id().equals(rules.defaultFieldId()))) {
                path.remove(field.id());
                return;
            }
            var source = find(entity, rules.defaultFieldId());
            visit(entity, source, path, visited, result, initializing);
            if ("REFERENCE".equals(rules.defaultSource())) {
                result.computeIfAbsent(source, ignored -> new ArrayList<>()).add(field);
            }
        }
        path.remove(field.id());
    }

    List<Row> fill(Section entity, List<Row> rows) {
        if (rows.isEmpty() || entity.fields().stream().noneMatch(field -> field.rules() != null && "REFERENCE".equals(field.rules().defaultSource()))) {
            return rows;
        }
        var sources = sources(entity, true);
        var copies = new ArrayList<Row>();
        for (var row : rows) {
            check(row != null && row.values() != null && row.values().size() <= entity.fields().size(), "请核对" + entity.name() + "字段");
            copies.add(row.id() == null ? row.withValues(new LinkedHashMap<>(row.values())) : row);
        }
        sources.forEach((source, targets) -> fill(entity, copies, source, targets));
        return copies;
    }

    private void fill(Section entity, List<Row> rows, Field source, List<Field> targets) {
        var filter = source.rules() == null ? null : source.rules().filter();
        var dependency = filter == null || filter.fieldId() == null ? null : find(entity, filter.fieldId());
        // 同一引用在不同分录中的过滤上下文可能不同，按条件和标识分组，复用编辑候选的权限与过滤。
        Map<Object, Map<Long, List<Row>>> groups = new LinkedHashMap<>();
        for (var row : rows) {
            if (row.id() != null || targets.stream().allMatch(target -> row.values().containsKey(target.key()))) {
                continue;
            }
            var effective = BillRowRules.effective(entity, row.values(), null, context);
            var value = effective.get(source.key());
            if (BillValues.empty(value)) {
                continue;
            }
            var expected = dependency == null ? null : effective.get(dependency.key());
            groups.computeIfAbsent(expected, ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(Long.valueOf((String) value), ignored -> new ArrayList<>()).add(row);
        }
        groups.forEach((expected, requests) -> {
            var form = new BillReferenceForm();
            form.setFieldId(source.id());
            form.setPageSize(BillFieldChecks.MAX_CHOICES);
            form.setIds(List.copyOf(requests.keySet()));
            form.setFilterValue(expected);
            var items = references.options(model, form, context.orgId(), context.userId()).getRecords().stream()
                    .collect(Collectors.toMap(BillReferenceVO::id, item -> item));
            requests.forEach((id, matches) -> {
                var item = items.get(id);
                check(item != null, source.name() + "的引用已失效或超出选择范围");
                for (var row : matches) {
                    for (var target : targets) {
                        if (!row.values().containsKey(target.key())) {
                            var property = target.rules().referenceProperty();
                            check(!property.startsWith("field:") || item.properties().containsKey(property), "无权读取引用带出属性：" + target.name());
                            row.values().put(target.key(), item.value(property));
                        }
                    }
                }
            });
        });
    }

}
