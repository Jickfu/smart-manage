package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillListView.Filter;
import sm.system.form.PageForm;
import sm.system.query.ListSqlQuery;
import sm.system.query.ListSqlQuery.Condition;
import sm.system.query.ListSqlQuery.Field;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 只把设计允许的路径登记为查询键。表头筛选基于投影值，查询区基于原始字段，二者可叠加。 */
final class BillListFilters {
    static final String COLUMN = "col:";
    private static final String ALL = "all:";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private BillListFilters() {
    }

    static ListSqlQuery requested(BillListFields fields, BillListForm request) {
        var allowed = new HashMap<String, Field>();
        Stream.concat(fields.view.common().stream(), fields.view.advanced().stream())
                .forEach(path -> register(allowed, fields, path));
        for (var column : fields.view.columns()) {
            boolean sortable = Boolean.TRUE.equals(column.sortable());
            boolean filter = Boolean.TRUE.equals(column.filterable());
            if (filter || sortable) {
                String key = COLUMN + column.id();
                var feature = fields.require(column.path()).query(key, sortable);
                allowed.put(key, filter ? feature : new Field(key, feature.valueType(), Set.of(), true));
            }
        }
        return ListSqlQuery.of(request, allowed);
    }

    private static void register(Map<String, Field> allowed, BillListFields fields, String path) {
        var source = fields.require(path);
        allowed.put(path, source.query(path, false));
        if (source.multiple()) {
            allowed.put(ALL + path, new Field(ALL + path, source.query(path, false).valueType(), Set.of(sm.system.query.ListQueryUtil.Operator.IN), false));
        }
    }

    /** 固定条件也走项目的类型、日期与运算符校验，前端清空条件不会影响这部分。 */
    static List<Condition> configured(BillListFields fields, List<Filter> filters) {
        if (filters.isEmpty()) {
            return List.of();
        }
        var allowed = new HashMap<String, Field>();
        var conditions = new ArrayList<Map<String, Object>>();
        for (Filter filter : filters) {
            String path = filter.path();
            register(allowed, fields, path);
            boolean all = "ALL".equals(filter.operator());
            var values = filter.values();
            var condition = new HashMap<String, Object>();
            condition.put("field", all ? ALL + path : path);
            condition.put("operator", all ? "IN" : filter.operator());
            switch (filter.operator()) {
                case "IN", "ALL", "BETWEEN" -> condition.put("values", values);
                case "TODAY", "THIS_WEEK", "THIS_MONTH", "LAST_MONTH", "PAST_MONTH", "PAST_THREE_MONTHS", "EMPTY", "NOT_EMPTY" ->
                    check(values.isEmpty(), "该条件不需要额外参数");
                default -> {
                    check(values.size() == 1, "请输入筛选值");
                    condition.put("value", values.getFirst());
                }
            }
            conditions.add(condition);
        }
        var form = new PageForm();
        form.setFilters(JSON.writeValueAsString(conditions));
        return ListSqlQuery.of(form, allowed).conditions();
    }

    static String path(String key) {
        return key.startsWith(ALL) ? key.substring(ALL.length()) : key;
    }

    static String predicate(String expression, BillListFields.Source source, Condition condition, List<Object> params) {
        if (condition.begin() != null) {
            params.add(condition.begin());
            params.add(condition.endExclusive());
            return "(" + expression + " >= ? AND " + expression + " < ?)";
        }
        return switch (condition.operator()) {
            case IN -> {
                var values = condition.values();
                check(values.size() <= 100, "筛选值最多100项");
                var slots = String.join(",", Collections.nCopies(values.size(), "?"));
                if (source.multiple()) {
                    values.forEach(value -> params.add(value.toString()));
                    String operator = condition.column().startsWith(ALL) ? " @> " : " && ";
                    yield expression + operator + "ARRAY[" + slots + "]::text[]";
                }
                params.addAll(values);
                yield expression + " IN (" + slots + ")";
            }
            case EMPTY, NOT_EMPTY -> {
                String empty = source.multiple()
                        ? "coalesce(cardinality(" + expression + "),0) = 0"
                        : source.reference() ? expression + " IS NULL" : "coalesce(" + expression + ",'') = ''";
                yield (condition.operator() == sm.system.query.ListQueryUtil.Operator.EMPTY ? "(" : "NOT (") + empty + ")";
            }
            case CONTAINS, NOT_CONTAINS, STARTS_WITH, ENDS_WITH -> {
                String text = condition.likeValue();
                params.add(switch (condition.operator()) {
                    case STARTS_WITH -> text + "%";
                    case ENDS_WITH -> "%" + text;
                    default -> "%" + text + "%";
                });
                yield expression + (condition.operator() == sm.system.query.ListQueryUtil.Operator.NOT_CONTAINS ? " NOT LIKE ?" : " LIKE ?");
            }
            default -> {
                params.add(condition.value());
                yield expression + switch (condition.operator()) {
                    case EQ -> " = ?";
                    case NE -> " <> ?";
                    case GT -> " > ?";
                    case GE -> " >= ?";
                    case LT -> " < ?";
                    case LE -> " <= ?";
                    default -> throw new IllegalStateException("筛选条件尚未标准化");
                };
            }
        };
    }
}
