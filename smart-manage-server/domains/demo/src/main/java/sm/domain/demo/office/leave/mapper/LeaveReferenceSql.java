package sm.domain.demo.office.leave.mapper;

import java.util.Map;

import org.apache.ibatis.annotations.Param;

import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 请假单头允许对外引用的标量。属性键只用于查找本模块声明的表达式，不参与 SQL 拼接。 */
public final class LeaveReferenceSql {
    private static final Map<String, String> COLUMNS = Map.of(
            "bizDate", "to_char(biz_date, 'YYYY-MM-DD')",
            "billStatus", "CAST(bill_status AS text)",
            "field:reason", "reason",
            "field:leaveType", "leave_type",
            "field:days", "CAST(days AS text)",
            "field:startTime", dateTime("start_time"),
            "field:endTime", dateTime("end_time"));

    private LeaveReferenceSql() {
    }

    public static String select(@Param("ref") BillObjectRef ref, @Param("query") BillReferenceQuery query) {
        if (ref.nameFieldId() != null && !"reason".equals(ref.nameFieldId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请假引用的名称字段无效");
        }
        String name = ref.nameFieldId() == null ? "number" : "coalesce(nullif(reason, ''), number)";
        var sql = new StringBuilder("SELECT id, number, ").append(name).append(" AS ref_name");
        for (int index = 0; index < ref.properties().size(); index++) {
            var expression = COLUMNS.get(ref.properties().get(index).id());
            if (expression == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "请假引用属性未开放");
            }
            sql.append(", ").append(expression).append(" AS item_").append(index);
        }
        // 范围始终由模块的组织与 VIEW 条件构造，关键字和属性过滤只能进一步收窄。
        sql.append(" FROM t_demo_leave ${ew.customSqlSegment}");
        if (query.ids() != null) {
            // 列表条件可能涉及大量历史 ID，统一绑定为一个数组，不将 ID 拼入 SQL。
            sql.append(" AND id = ANY(#{ids,typeHandler=org.apache.ibatis.type.ArrayTypeHandler})");
        }
        if (!query.keyword().isEmpty()) {
            sql.append(" AND (strpos(number, #{query.keyword}) > 0 OR strpos(").append(name).append(", #{query.keyword}) > 0)");
        }
        if (query.attribute() != null) {
            String column = switch (query.attribute()) {
                case "id" -> "CAST(id AS text)";
                case "number" -> "number";
                case "name" -> name;
                default -> ref.properties().stream().anyMatch(item -> item.id().equals(query.attribute())) ? COLUMNS.get(query.attribute()) : null;
            };
            if (column == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "请假引用过滤属性无效");
            }
            sql.append(" AND ").append(switch (query.operator()) {
                case "EQ" -> column + " = #{query.expected}";
                case "CONTAINS" -> "strpos(" + column + ", #{query.expected}) > 0";
                case "PREFIX" -> "starts_with(" + column + ", #{query.expected})";
                default -> throw new BizException(ResultEnum.PARAM_ERROR, "请假引用过滤条件无效");
            });
        }
        return sql.append(" ORDER BY number, id").toString();
    }

    /** 与整单读取使用的 LocalDateTime.toString() 一致，精确到分钟时不强加秒，小数部分保留毫秒或微秒。 */
    private static String dateTime(String column) {
        return "to_char(" + column + ", 'YYYY-MM-DD\"T\"HH24:MI' || CASE"
                + " WHEN " + column + " = date_trunc('minute'," + column + ") THEN ''"
                + " WHEN " + column + " = date_trunc('second'," + column + ") THEN ':SS'"
                + " WHEN " + column + " = date_trunc('milliseconds'," + column + ") THEN ':SS.MS'"
                + " ELSE ':SS.US' END)";
    }
}
