package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO.Physical;
import sm.system.exception.BizException;

import static sm.domain.sys.development.billdesign.service.BillTableFields.relationTable;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relations;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.isHead;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.ownerIndex;

/** 只读比较。只有生效版本拥有的表可读取实际结构，草稿或旧版提到的其他表仅提示名称占用。 */
@Component
class BillPhysicalComparison {
    private final BillTableSchema schema;

    BillPhysicalComparison(JdbcTemplate jdbc) {
        schema = new BillTableSchema(jdbc);
    }

    private record Table(String name, String key, String parent, String entryOwner, Map<String, BillTableSchema.Column> columns,
            Map<String, String> businessKeys, Set<String> constraints, String index, String indexDefinition) {
    }

    List<Physical> compare(BillDefinitionForm installed, BillDefinitionForm candidate) {
        List<Physical> result = new ArrayList<>();
        var published = new LinkedHashMap<String, Table>();
        var target = new LinkedHashMap<String, Table>();
        if (installed != null) {
            describe(installed, published);
        }
        try {
            describe(candidate, target);
        } catch (BizException invalid) {
            // 草稿允许未完成的物理绑定，不能因此阻断已有正式版和语义差异的查看。
            target.clear();
            result.add(new Physical("TABLE", candidate.name(), candidate.objectKey(), "待完善", null, null, null, invalid.getMessage(), false));
        }
        var tables = new LinkedHashSet<>(published.keySet());
        tables.addAll(target.keySet());
        for (var name : tables) {
            compare(result, name, published.get(name), target.get(name));
        }
        return List.copyOf(result);
    }

    private static void describe(BillDefinitionForm model, Map<String, Table> tables) {
        String parent = table(model, model.entities().getFirst());
        for (var entity : model.entities()) {
            String name = table(model, entity);
            var columns = new LinkedHashMap<String, BillTableSchema.Column>();
            BillTableSchema.columns(model, entity).forEach((key, column) -> columns.put(key.replace("\"", ""), column));
            var keys = new LinkedHashMap<String, String>();
            for (var field : entity.fields()) {
                if (!BillTableFields.relation(field)) {
                    keys.put(field.column(), field.key());
                }
            }
            String index = isHead(entity) ? ownerIndex(entity) : null;
            String definition = index == null ? null : BillTableSchema.ownerDefinition(model, entity);
            var details = new Table(entity.name(), entity.key(), parent, BillTableSchema.entryOwner(model, entity), columns, keys, BillTableSchema.keys(model, entity), index, definition);
            BillChecks.check(tables.put(name, details) == null, "实体物理表重名");
            if (relations(entity)) {
                var references = new Table(entity.name() + "多选引用", entity.key(), name, name, BillTableSchema.referenceColumns(), Map.of(),
                        BillTableSchema.referenceKeys(entity), null, null);
                BillChecks.check(tables.put(relationTable(name), references) == null, "多选引用关系表重名");
            }
        }
    }

    private void compare(List<Physical> rows, String name, Table published, Table target) {
        Table subject = target == null ? published : target;
        var actual = published == null ? Map.<String, BillTableSchema.Shape>of() : schema.actualColumns(name);
        String state = !actual.isEmpty() ? "已建表" : schema.exists(name) ? "名称已占用" : null;
        rows.add(row("TABLE", subject.name(), subject.key(), name, null, published == null ? null : "已建表", state, target == null ? null : "已建表"));
        var before = published == null ? Map.<String, BillTableSchema.Column>of() : published.columns();
        var after = target == null ? Map.<String, BillTableSchema.Column>of() : target.columns();
        var columns = new LinkedHashSet<>(before.keySet());
        columns.addAll(after.keySet());
        columns.addAll(actual.keySet());
        for (String column : columns) {
            var description = after.getOrDefault(column, before.get(column));
            String key = after.containsKey(column) ? target.businessKeys().get(column) : published.businessKeys().get(column);
            var found = actual.get(column);
            var expected = before.get(column);
            // 现场异常的默认表达式可能包含业务常量，只展示类型和偏离提示。
            String value = found == null ? null : found.ddl();
            if (found != null && found.defaultValue() != null && (expected == null || !found.equals(expected.shape()))) {
                value = found.type() + (found.required() ? " NOT NULL" : "") + "（默认值异常）";
            }
            rows.add(row("COLUMN", description == null ? "未登记列" : description.label(), key, name, column,
                    expected == null ? null : expected.shape().ddl(), value, after.containsKey(column) ? after.get(column).shape().ddl() : null));
        }
        var constraints = published == null ? List.<String>of() : schema.actualKeys(published.parent(), name, published.entryOwner());
        var displayed = constraints.stream().map(value -> published.constraints().contains(value) ? value : "未登记约束").toList();
        rows.add(row("CONSTRAINT", "表约束", null, name, null, published == null ? null : summary(published.constraints()),
                summary(displayed), target == null ? null : summary(target.constraints())));
        String expected = published == null ? null : published.indexDefinition();
        String desired = target == null ? null : target.indexDefinition();
        if (expected != null || desired != null) {
            String index = expected == null ? target.index() : published.index();
            String observed = expected == null ? null : schema.actualIndex(name, index);
            if (observed != null && !observed.equals(expected)) {
                observed = "索引定义不一致";
            } else if (observed == null && schema.exists("public." + index)) {
                observed = "名称已占用或索引失效";
            }
            rows.add(row("INDEX", "查询索引", null, name, index, expected, observed, desired));
        }
    }

    private static Physical row(String kind, String label, String key, String table, String column, String published, String actual, String target) {
        return new Physical(kind, label, key, table, column, published, actual, target, !Objects.equals(published, actual));
    }

    private static String summary(Collection<String> values) {
        return values.isEmpty() ? null : values.stream().sorted().collect(Collectors.joining("；"));
    }
}
