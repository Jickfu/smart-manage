package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.form.BillListView.Column;
import sm.system.query.ListQueryUtil.Operator;
import sm.system.query.ListQueryUtil.ValueType;
import sm.system.query.ListSqlQuery;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 以发布的实体定义为唯一字段来源。按对象种类开放系统字段，不开放物理列或审计信息。 */
final class BillListFields {
    static final String NUMBER = "sys:number";
    static final String DATE = "sys:bizDate";
    static final String STATUS = "sys:billStatus";
    static final String ENABLED = "sys:enabled";
    private final Map<String, Source> sources = new HashMap<>();
    final BillListView view;
    final Section detail;

    BillListFields(BillDefinitionForm model) {
        view = model.listView() == null ? legacy(model) : model.listView();
        detail = model.entities().stream().skip(1).filter(entity -> entity.id().equals(view.detailId())).findFirst().orElse(null);
        check(view.detailId() == null || detail != null, "列表展开的明细实体不存在");
        var head = model.entities().getFirst();
        sources.put(NUMBER, new Source(head, null, "TEXT", false));
        if (model.hasMasterData()) {
            sources.put(ENABLED, new Source(head, null, "BOOLEAN", false));
        } else {
            sources.put(DATE, new Source(head, null, "DATE", false));
            sources.put(STATUS, new Source(head, null, "ENUM", false));
        }
        for (var entity : model.entities()) {
            for (var field : entity.fields()) {
                var source = new Source(entity, field, field.type(), false);
                sources.put(field.id(), source);
                if (source.reference()) {
                    // 表格仍投影引用 ID 供统一回显，查询则按公开属性的实际类型构造条件。
                    var property = new Source(entity, field, "TEXT", true);
                    sources.put(field.id() + ".name", property);
                    sources.put(field.id() + ".number", property);
                    if (field.objectRef() != null) {
                        for (var extra : field.objectRef().properties()) {
                            sources.put(field.id() + "." + extra.id(), new Source(entity, field, extra.type(), true));
                        }
                    }
                }
            }
        }
    }

    /** 只有实际启用了属性查询的设计才需要升级格式，已有展示列保持原格式。 */
    static boolean usesPropertyFilters(BillDefinitionForm model) {
        var view = model.listView();
        if (view == null) {
            return false;
        }
        return Stream.of(view.quick(), view.common(), view.advanced()).filter(Objects::nonNull)
                .flatMap(List::stream).anyMatch(BillListFields::propertyPath)
                || Stream.of(view.fixedFilters(), view.defaultFilters()).filter(Objects::nonNull)
                        .flatMap(List::stream).anyMatch(item -> item != null && propertyPath(item.path()))
                || view.columns() != null && view.columns().stream().anyMatch(column -> column != null && Boolean.TRUE.equals(column.filterable()) && propertyPath(column.path()));
    }

    private static boolean propertyPath(String path) {
        return path != null && path.contains(".");
    }

    /** 在构建 SQL 前统一收窄投影、排序和允许用户参与的筛选。固定条件属于既有数据范围，不能被裁掉。 */
    static BillDefinitionForm readable(BillDefinitionForm model, BillFieldAccess access) {
        if (access.hidden().isEmpty()) {
            return model;
        }
        var fields = new BillListFields(model);
        var view = fields.view;
        Predicate<String> allowed = path -> {
            var field = fields.require(path).field();
            return field == null || access.readable(field.id());
        };
        var columns = view.columns().stream().filter(column -> allowed.test(column.path())).toList();
        boolean sortable = columns.stream().anyMatch(column -> column.id().equals(view.sortId()));
        var filtered = new BillListView(columns, view.quick().stream().filter(allowed).toList(), view.match(),
                view.common().stream().filter(allowed).toList(), view.advanced().stream().filter(allowed).toList(),
                view.fixedFilters(), view.defaultFilters().stream().filter(filter -> allowed.test(filter.path())).toList(), view.detailId(),
                sortable ? view.sortId() : null, sortable ? view.sortOrder() : null, view.separateRows());
        return new BillDefinitionForm(model.objectKey(), model.name(), model.entities(), model.layout(), model.listFields().stream().filter(access::readable).toList(),
                model.operations(), model.plugins(), filtered, model.workflowEnabled(), model.masterData(), model.numbering(), model.attachments(),
                model.dataPolicy(), model.sourceLockedFields(), model.rules(), model.commands());
    }

    Source require(String path) {
        var source = sources.get(path);
        check(source != null, "列表字段或引用属性不存在");
        return source;
    }

    boolean grouped(Source source) {
        return !"head".equals(source.entity().key()) && source.entity() != detail;
    }

    record Source(Section entity, Field field, String type, boolean property) {
        boolean reference() {
            return Set.of("USER", "ORG", "BASIC", "REFERENCE", "MULTI_REFERENCE").contains(type);
        }

        boolean multiple() {
            return "MULTI_REFERENCE".equals(type) || "MULTI_ENUM".equals(type);
        }

        boolean number() {
            return "INTEGER".equals(type) || "DECIMAL".equals(type);
        }

        boolean sortable() {
            return !property && !reference() && !multiple();
        }

        boolean queryable() {
            return !property || !"MULTI_REFERENCE".equals(field.type());
        }

        ListSqlQuery.Field query(String key, boolean sortable) {
            check(queryable(), "多选引用属性只支持展示，请选择引用字段本身进行查询");
            if (reference() || multiple()) {
                ValueType valueType = reference() ? ValueType.LONG : ValueType.ENUM;
                return new ListSqlQuery.Field(key, valueType, Set.of(Operator.IN, Operator.EMPTY, Operator.NOT_EMPTY), false);
            }
            return switch (type) {
                case "TEXT" -> ListSqlQuery.string(key, sortable);
                case "INTEGER", "DECIMAL" -> ListSqlQuery.number(key, sortable);
                case "DATE" -> ListSqlQuery.date(key, sortable);
                case "DATETIME" -> ListSqlQuery.dateTime(key, sortable);
                case "BOOLEAN" -> ListSqlQuery.bool(key, sortable);
                case "ENUM" -> ListSqlQuery.enumeration(key, sortable);
                default -> throw new IllegalArgumentException("未知列表字段类型");
            };
        }
    }

    private static BillListView legacy(BillDefinitionForm model) {
        var columns = new ArrayList<Column>();
        for (String path : model.hasMasterData() ? List.of(NUMBER, ENABLED) : List.of(NUMBER, DATE, STATUS)) {
            columns.add(new Column(path.substring(4), path, null, null, null, null, null, null, NUMBER.equals(path), true, true, false));
        }
        for (String field : model.listFields()) {
            columns.add(new Column("field-" + field, field, null, null, null, null, null, null, false, false, false, false));
        }
        var quick = new ArrayList<>(List.of(NUMBER));
        if (model.hasMasterData()) {
            model.entities().getFirst().fields().stream().filter(field -> "name".equals(field.key())).map(Field::id).findFirst().ifPresent(quick::add);
        }
        return new BillListView(columns, quick, "CONTAINS", List.of(), List.of(), List.of(), List.of(), null, null, null, false);
    }
}
