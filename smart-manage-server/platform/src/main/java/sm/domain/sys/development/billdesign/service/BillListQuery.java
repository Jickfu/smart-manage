package sm.domain.sys.development.billdesign.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillListView.Column;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRowScope.Purpose;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 每次查询只构建一个执行计划。单头分页不连接明细表，只有明确指定的一个展开实体能增加行数。 */
final class BillListQuery {
    private final BillDefinitionForm model;
    private final UserDataScopeReader scopes;
    private final BillListProperties properties;
    private final BillListFields fields;
    private final String head;
    private final String detail;
    private final Map<String, Column> columns = new HashMap<>();

    BillListQuery(BillDefinitionForm model, UserDataScopeReader scopes, BillListProperties properties) {
        this.model = model;
        this.scopes = scopes;
        this.properties = properties;
        fields = new BillListFields(model);
        head = table(model, model.entities().getFirst());
        detail = fields.detail == null ? null : table(model, fields.detail);
        fields.view.columns().forEach(column -> columns.put(BillListFilters.COLUMN + column.id(), column));
    }

    private String requested(long orgId, long userId, BillListForm request, BillDefinitionForm group, ListSqlQuery query, List<Object> params) {
        String source = scopedSource(orgId, userId, params, Purpose.READ);
        source += MasterDataHierarchy.filter(model, group, head, orgId, userId, request, true, properties, params);
        source += search(request.getKeyword(), params);
        return source + restrictions(BillListFilters.configured(fields, fields.view.fixedFilters()), query.conditions(), params);
    }

    /** 与列表使用同一筛选，先按排序取每张单第一次出现的位置，再限制整单数量。勾选只缩小范围。 */
    List<Long> exportIds(JdbcTemplate jdbc, long orgId, long userId, BillListForm request, BillDefinitionForm group, List<Long> ids, int limit) {
        var query = BillListFilters.requested(fields, request);
        var params = new ArrayList<>();
        var source = requested(orgId, userId, request, group, query, params);
        if (ids != null) {
            source += " AND " + head + ".id = ANY(?)";
            params.add(new SqlArrayValue("int8", ids.toArray()));
        }
        params.add(limit + 1);
        String sql = detail == null
                ? "SELECT " + head + ".id" + source + order(query)
                : "SELECT id FROM (SELECT " + head + ".id, row_number() OVER (" + order(query) + ") AS position" + source
                        + ") ranked GROUP BY id ORDER BY min(position)";
        var selected = jdbc.queryForList(sql + " LIMIT ?", Long.class, params.toArray());
        check(selected.size() <= limit, "导出超过上限，请缩小查询范围");
        check(ids == null || selected.size() == ids.size(), "勾选记录已变化或超出可见范围，请刷新列表");
        return selected;
    }

    PageData<BillRecordVO> page(JdbcTemplate jdbc, long orgId, long userId, BillListForm request, BillDefinitionForm group) {
        var query = BillListFilters.requested(fields, request);
        List<Object> params = new ArrayList<>();
        String source = requested(orgId, userId, request, group, query, params);
        long count = jdbc.queryForObject("SELECT count(*)" + source, Long.class, params.toArray());
        int size = request.getPageSize();
        int page = request.getPageNum();
        params.add(size);
        params.add((page - 1L) * size);
        // 同字段的名称、编码等属性只读一次 ID，之后按本页统一回显。
        Map<String, Projection> selected = new LinkedHashMap<>();
        String sql = "SELECT " + headerColumns();
        if (detail != null) {
            sql += ", " + detail + ".id AS detail_id";
        }
        var selection = new StringBuilder(sql);
        for (var column : fields.view.columns()) {
            var sourceField = fields.require(column.path());
            if (sourceField.field() != null && !selected.containsKey(sourceField.field().id())) {
                String alias = "item_" + selected.size();
                selected.put(sourceField.field().id(), new Projection(sourceField, alias));
                selection.append(", ").append(BillTableFields.projection(sourceField.field(), project(column), alias));
            }
        }
        String statement = selection + source + order(query) + " LIMIT ? OFFSET ?";
        var records = jdbc.query(statement, (result, index) -> record(result, selected), params.toArray());
        return PageData.of(count, page, size, records);
    }

    /** 跨单查询按单据分页。展开分录只参与固定条件，计数和分页均须先按单头去重。 */
    BillPage summary(JdbcTemplate jdbc, long orgId, long userId, BillQuery query) {
        List<Object> params = new ArrayList<>();
        // 转换选择与试算、正式下推共用源单范围。
        String source = filteredSource(orgId, userId, params, Purpose.SOURCE);
        if (query.number() != null) {
            source += " AND " + head + ".number = ?";
            params.add(query.number());
        }
        String count = detail == null ? "count(*)" : "count(DISTINCT " + head + ".id)";
        long total = jdbc.queryForObject("SELECT " + count + source, Long.class, params.toArray());
        params.add(query.pageSize());
        params.add((query.pageNum() - 1L) * query.pageSize());
        String select = detail == null ? "SELECT " : "SELECT DISTINCT ";
        String statement = select + headerColumns() + source + " ORDER BY " + head + ".id DESC LIMIT ? OFFSET ?";
        var items = jdbc.query(statement, BillTableFields::header, params.toArray());
        return new BillPage(total, items);
    }

    private String headerColumns() {
        if (model.hasMasterData()) {
            return head + ".id," + head + ".version," + head + ".number," + head + ".enabled" + (model.masterData().tree() ? "," + head + ".parent_id" : "");
        }
        return List.of("id", "version", "number", "biz_date", "bill_status").stream()
                .map(column -> head + "." + column).collect(Collectors.joining(","));
    }

    /** 当前用户可见单据已经引用的 ID 子查询。绑定参数按占位顺序保存，不在对象契约中传递 SQL。 */
    record UsedIds(String sql, List<Object> args) {
    }

    UsedIds usedIds(Section entity, Field field, long orgId, long userId) {
        var view = fields.view;
        check(view.common() != null && view.common().contains(field.id()) || view.advanced() != null && view.advanced().contains(field.id()),
                "该引用字段未开放列表筛选");
        var args = new ArrayList<>();
        String owner = table(model, entity);
        String source = owner + " owner";
        String key = "owner." + (entity == model.entities().getFirst() || entity == fields.detail ? "id" : "parent_id");
        String projection;
        if (BillTableFields.relation(field)) {
            source += " JOIN " + BillTableFields.relationTable(owner) + " ref ON ref.owner_id=owner.id AND ref.field_id=?";
            args.add(field.id());
            projection = "ref.target_id";
        } else {
            projection = "owner." + BillTableFields.column(field);
        }
        String visible = visibleOwnerIds(entity, orgId, userId, args);
        return new UsedIds("SELECT " + projection + " FROM " + source + " WHERE " + key + " IN (" + visible + ")", List.copyOf(args));
    }

    /** 引用筛选候选与列表沿用相同的所有权和固定条件，不随用户临时查询收窄。 */
    String visibleOwnerIds(Section entity, long orgId, long userId, List<Object> params) {
        return "SELECT " + (entity == fields.detail ? detail : head) + ".id" + filteredSource(orgId, userId, params);
    }

    /** 全局共享仅作用于引用。维护页及其筛选候选始终限定当前组织。 */
    String visibleReferenceIds(long orgId, long userId, List<Object> params) {
        return "SELECT " + head + ".id" + filteredSource(referenceOwner(orgId), userId, params);
    }

    /** 树展示和表格按节点筛选共用可见范围。只有维护本树时可查看本组织的停用记录。 */
    String visibleTreeNodes(long orgId, long userId, boolean own, List<Object> params) {
        Long owner = own ? Long.valueOf(orgId) : referenceOwner(orgId);
        return "SELECT id,parent_id,number,CAST(name AS text) AS name,enabled" + filteredSource(owner, userId, params) + (own ? "" : " AND enabled");
    }

    private Long referenceOwner(long orgId) {
        return model.hasMasterData() && model.masterData().global() ? null : orgId;
    }

    private String filteredSource(Long orgId, long userId, List<Object> params) {
        return filteredSource(orgId, userId, params, Purpose.READ);
    }

    private String filteredSource(Long orgId, long userId, List<Object> params, Purpose purpose) {
        return scopedSource(orgId, userId, params, purpose)
                + restrictions(BillListFilters.configured(fields, fields.view.fixedFilters()), List.of(), params);
    }

    private String scopedSource(Long orgId, long userId, List<Object> params, Purpose purpose) {
        String source = " FROM " + head;
        if (detail != null) {
            // 暂存时允许没有分录，展开分页也应保留单头，供用户重新打开补录。
            source += " LEFT JOIN " + detail + " ON " + relation(detail);
        }
        if (orgId == null) {
            return source + " WHERE true";
        }
        if (model.hasMasterData()) {
            params.add(orgId);
            return source + " WHERE " + head + ".org_id = ?";
        }
        var scope = BillRowScope.resolve(model, orgId, userId, scopes, purpose);
        params.addAll(scope.parameters());
        return source + " WHERE " + scope.condition();
    }

    private record Projection(BillListFields.Source source, String alias) {
    }

    private BillRecordVO record(ResultSet result, Map<String, Projection> selected) throws SQLException {
        Map<String, Object> values = new LinkedHashMap<>();
        Map<String, List<BillRecordVO.Row>> entries = new LinkedHashMap<>();
        Long detailRow = detail == null ? null : result.getObject("detail_id", Long.class);
        if (fields.detail != null) {
            entries.put(fields.detail.key(), detailRow == null ? List.of() : List.of(new BillRecordVO.Row(detailRow, new LinkedHashMap<>())));
        }
        for (var projection : selected.values()) {
            if (projection.source().entity() == fields.detail && detailRow == null) {
                continue;
            }
            var field = projection.source().field();
            String key = projection.source().entity().key();
            Map<String, Object> row = "head".equals(key)
                    ? values
                    : entries.computeIfAbsent(key, ignored -> List.of(new BillRecordVO.Row(null, new LinkedHashMap<>()))).getFirst().values();
            row.put(field.key(), BillTableFields.readValue(result, field, projection.alias()));
        }
        if (model.hasMasterData()) {
            return BillTableFields.masterRecord(model, result, values);
        }
        return new BillRecordVO(result.getLong("id"), result.getInt("version"), result.getString("number"),
                result.getObject("biz_date", LocalDate.class), result.getString("bill_status"), values, entries);
    }

    private String search(String keyword, List<Object> params) {
        if (keyword == null || keyword.isBlank()) {
            return "";
        }
        check(!fields.view.quick().isEmpty() && keyword.length() <= 500 && !keyword.contains("\0"), "快捷查询字段或关键字无效");
        var conditions = new ArrayList<String>();
        for (String path : fields.view.quick()) {
            var source = fields.require(path);
            String match = filter(path, null, value -> {
                params.add(keyword.strip());
                return switch (Objects.requireNonNullElse(fields.view.match(), "CONTAINS")) {
                    case "EQ" -> value + " = ?";
                    case "STARTS_WITH" -> "starts_with(" + value + ", ?)";
                    default -> "strpos(" + value + ", ?) > 0";
                };
            }, params);
            conditions.add(fields.grouped(source) ? exists(source.entity(), match) : match);
        }
        return " AND (" + String.join(" OR ", conditions) + ")";
    }

    private String filter(String path, Column column, Function<String, String> predicate, List<Object> params) {
        var source = fields.require(path);
        var expression = column == null ? raw(path) : project(column);
        if (!source.property()) {
            return predicate.apply(expression);
        }
        // 分录先按原有规则确定「当前行」或「展示行」的引用 ID，再按目标权限匹配其属性。
        var property = path.substring(source.field().id().length() + 1);
        return properties.match(source, expression, property, predicate, params);
    }

    private String condition(String path, Column column, ListSqlQuery.Condition condition, List<Object> params) {
        return filter(path, column, value -> BillListFilters.predicate(value, fields.require(path), condition, params), params);
    }

    private String restrictions(List<ListSqlQuery.Condition> fixed, List<ListSqlQuery.Condition> requested, List<Object> params) {
        var conditions = new ArrayList<>(fixed);
        conditions.addAll(requested);
        var expressions = new ArrayList<String>();
        boolean requiresDetail = false;
        // 分组后再绑定参数。若先按输入顺序绑定，交错的单头和明细条件会将值传给错误的占位符。
        Map<Section, List<ListSqlQuery.Condition>> grouped = new LinkedHashMap<>();
        for (var condition : conditions) {
            Column column = columns.get(condition.column());
            String path = column == null ? BillListFilters.path(condition.column()) : column.path();
            var source = fields.require(path);
            if (column == null && source.entity() == fields.detail) {
                requiresDetail = true;
            }
            if (column == null && fields.grouped(source)) {
                if (Boolean.TRUE.equals(fields.view.separateRows())) {
                    expressions.add(exists(source.entity(), condition(path, null, condition, params)));
                } else {
                    grouped.computeIfAbsent(source.entity(), ignored -> new ArrayList<>()).add(condition);
                }
            } else {
                expressions.add(condition(path, column, condition, params));
            }
        }
        // 表头条件筛选投影值，原始明细条件（包括“为空”）则必须有实际分录命中。
        if (requiresDetail) {
            expressions.add(detail + ".id IS NOT NULL");
        }
        grouped.forEach((entity, group) -> {
            var predicates = new ArrayList<String>();
            for (var condition : group) {
                String path = BillListFilters.path(condition.column());
                predicates.add(condition(path, null, condition, params));
            }
            expressions.add(exists(entity, String.join(" AND ", predicates)));
        });
        return expressions.isEmpty() ? "" : " AND " + String.join(" AND ", expressions);
    }

    private String order(ListSqlQuery query) {
        String sortKey = query.sortColumn();
        String direction = query.sortOrder();
        if (sortKey == null && fields.view.sortId() != null) {
            sortKey = BillListFilters.COLUMN + fields.view.sortId();
            direction = fields.view.sortOrder();
        }
        String orderBy = " ORDER BY ";
        if (sortKey != null) {
            orderBy += project(columns.get(sortKey)) + ("ASC".equals(direction) ? " ASC" : " DESC") + " NULLS LAST, ";
        }
        return orderBy + head + ".id DESC" + (detail == null ? "" : ", " + detail + ".sort, " + detail + ".id");
    }

    private String exists(Section entity, String condition) {
        var name = table(model, entity);
        return "EXISTS (SELECT 1 FROM " + name + " WHERE " + relation(name) + " AND " + condition + ")";
    }

    private String relation(String name) {
        return name + ".parent_id = " + head + ".id";
    }

    private String project(Column column) {
        String value = raw(column.path());
        var source = fields.require(column.path());
        if (!fields.grouped(source)) {
            return value;
        }
        String name = table(model, source.entity());
        String from = " FROM " + name + " WHERE " + relation(name);
        String projection = switch (Objects.requireNonNullElse(column.aggregate(), "FIRST")) {
            case "SUM" -> "sum(" + value + ")" + from;
            case "MIN" -> "min(" + value + ")" + from;
            case "MAX" -> "max(" + value + ")" + from;
            default -> value + from + " ORDER BY " + name + ".sort, " + name + ".id LIMIT 1";
        };
        return "(SELECT " + projection + ")";
    }

    private String raw(String path) {
        return switch (path) {
            case BillListFields.NUMBER -> head + ".number";
            case BillListFields.DATE -> head + ".biz_date";
            case BillListFields.STATUS -> head + ".bill_status";
            case BillListFields.ENABLED -> head + ".enabled";
            default -> {
                var source = fields.require(path);
                yield BillTableFields.expression(table(model, source.entity()), source.field());
            }
        };
    }
}
