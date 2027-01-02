package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillListView.Column;
import sm.domain.sys.development.billdesign.model.form.BillListView.Filter;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 草稿也要能安全重开。发布时进一步确认存在可见列、排序及过滤条件完整可执行。 */
final class BillListChecks {
    private BillListChecks() {
    }

    static void validate(BillDefinitionForm model, boolean complete) {
        var view = model.listView();
        if (view == null) {
            return;
        }
        var fields = new BillListFields(model);
        check(view.columns() != null && view.columns().size() <= 150, "列表最多可配置150列");
        var keys = new HashSet<String>();
        var paths = new HashSet<String>();
        for (Column column : view.columns()) {
            check(column != null && BillChecks.safeKey(column.id()) && column.id().matches("[A-Za-z0-9_-]{1,90}") && keys.add(column.id()), "列表列标识无效或重复");
            check(paths.add(column.path()), "请勿重复添加列表列");
            checkColumn(fields, column);
        }
        check(!complete || view.columns().stream().anyMatch(column -> !Boolean.TRUE.equals(column.hidden()) && column.fixed() == null && column.width() == null),
                "列表至少保留一个可见、未固定的自动宽度列");
        check(view.sortId() == null && view.sortOrder() == null || view.sortOrder() != null && Set.of("ASC", "DESC").contains(view.sortOrder())
                && view.columns().stream().anyMatch(column -> column.id().equals(view.sortId()) && Boolean.TRUE.equals(column.sortable())), "列表默认排序无效");
        check(view.match() == null || Set.of("EQ", "CONTAINS", "STARTS_WITH").contains(view.match()), "快捷搜索匹配方式无效");
        checkPaths(fields, view.quick(), true);
        checkPaths(fields, view.common(), false);
        checkPaths(fields, view.advanced(), false);
        check(view.common().stream().noneMatch(view.advanced()::contains), "常用条件和方案查询不能重复设置同一字段");
        checkFilters(fields, view.fixedFilters(), false, complete);
        checkFilters(fields, view.defaultFilters(), true, complete);
    }

    private static void checkColumn(BillListFields fields, Column column) {
        var source = fields.require(column.path());
        check(column.title() == null || column.title().length() <= 100 && !column.title().contains("\0"), "列表标题长度或格式无效");
        check(column.width() == null || column.width() >= 40 && column.width() <= 600, "列表列宽应在40至600之间");
        check(column.fixed() == null || Set.of("left", "right").contains(column.fixed()), "列表列固定位置无效");
        check(column.align() == null || Set.of("left", "center", "right").contains(column.align()), "列表对齐方式无效");
        check(column.format() == null || !source.property() && switch (column.format()) {
            case "number" -> source.number();
            case "tags" -> source.multiple() || "ENUM".equals(source.type());
            case "date" -> "DATE".equals(source.type());
            default -> false;
        }, "请按列表列类型选择显示格式");
        check(!Boolean.TRUE.equals(column.sortable()) || source.sortable(), "该列不支持排序");
        check(!Boolean.TRUE.equals(column.filterable()) || source.queryable() && !source.reference() && !(source.property() && "ENUM".equals(source.type())),
                "多选引用属性仅供展示，引用本身和枚举属性请在查询区筛选");
        String aggregate = column.aggregate();
        check(aggregate == null || fields.grouped(source) && switch (aggregate) {
            case "FIRST" -> true;
            case "SUM" -> !source.property() && source.number();
            case "MIN", "MAX" -> !source.property() && (source.number() || Set.of("DATE", "DATETIME").contains(source.type()));
            default -> false;
        }, "请按列表列类型选择分录汇总方式");
    }

    private static void checkPaths(BillListFields fields, List<String> paths, boolean search) {
        check(paths != null && paths.size() <= 100 && paths.size() == new HashSet<>(paths).size(), "查询项重复或超过100项");
        for (String path : paths) {
            var source = fields.require(path);
            check(source.queryable() && (!search || "TEXT".equals(source.type())), search ? "快捷搜索只支持文本、单号和单选引用的文本属性" : "多选引用请使用引用字段本身进行查询");
        }
    }

    private static void checkFilters(BillListFields fields, List<Filter> conditions, boolean defaults, boolean complete) {
        check(conditions != null && conditions.size() <= 20, "筛选条件最多20项");
        var common = new HashSet<String>();
        for (var condition : conditions) {
            check(condition != null && condition.operator() != null && condition.values() != null && condition.values().size() <= 100
                    && condition.values().stream().allMatch(value -> value != null && !value.contains("\0")), "筛选参数无效");
            check(fields.require(condition.path()).queryable(), "多选引用属性不能用于查询条件");
            check(!defaults || fields.view.common().contains(condition.path()) || fields.view.advanced().contains(condition.path()), "默认条件必须属于常用条件或方案查询");
            check(!defaults || !fields.view.common().contains(condition.path()) || common.add(condition.path()), "常用字段只允许一个默认条件");
        }
        if (complete) {
            BillListFilters.configured(fields, conditions);
        }
    }
}
