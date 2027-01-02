package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.jdbc.support.SqlArrayValue;

import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/** 发布和运行时共用的物理绑定。请求中只出现业务键，表列及类型均取自服务端定义。 */
final class BillTableFields {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9_]{0,49}");
    private static final Set<String> RESERVED = Set.of("id", "number", "org_id", "biz_date", "bill_status", "version",
            "create_time", "update_time", "create_user", "update_user", "sort", "parent_id",
            "tableoid", "xmin", "xmax", "cmin", "cmax", "ctid");

    private BillTableFields() {
    }

    static String table(BillDefinitionForm definition, Section entity) {
        String name = entity.tableName();
        String domain = definition.objectKey().split("\\.", 2)[0];
        if (name == null || !IDENTIFIER.matcher(name).matches() || !name.startsWith("t_" + domain + "_")) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单据表名与所属领域不匹配");
        }
        return "public." + name;
    }

    static String parentColumn(Section entity) {
        return entity.parentEntryId() == null ? "" : ", parent_row_id";
    }

    static Long parentRowId(Section entity, ResultSet result) throws SQLException {
        return entity.parentEntryId() == null ? null : result.getLong("parent_row_id");
    }

    static String column(Field field) {
        String column = field.column();
        if (column == null || !IDENTIFIER.matcher(column).matches() || RESERVED.contains(column)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单据列名无效或占用系统列");
        }
        // 允许业务字段采用与 PostgreSQL 关键字同名的列。
        return "\"" + column + "\"";
    }

    static String type(Field field) {
        return switch (field.type()) {
            case "TEXT" -> "character varying(" + Objects.requireNonNullElse(field.maxLength(), 255) + ")";
            case "ENUM" -> "character varying(80)";
            case "MULTI_ENUM" -> "text[]";
            case "INTEGER", "BASIC", "USER", "ORG", "REFERENCE" -> "bigint";
            case "DECIMAL" -> "numeric(" + Objects.requireNonNullElse(field.precision(), 16) + "," + Objects.requireNonNullElse(field.scale(), 2) + ")";
            case "DATE" -> "date";
            case "DATETIME" -> "timestamp(0) without time zone";
            case "BOOLEAN" -> "boolean";
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "不支持该单据字段类型");
        };
    }

    static boolean relation(Field field) {
        return "MULTI_REFERENCE".equals(field.type());
    }

    static boolean relations(Section entity) {
        return entity.fields().stream().anyMatch(BillTableFields::relation);
    }

    static String relationTable(String ownerTable) {
        return ownerTable + "_refs";
    }

    /** 多选引用按行和字段标识关联。只接受发布定义中的稳定标识，列表与详情共用同一有序投影。 */
    static String expression(String ownerTable, Field field) {
        if (!relation(field)) {
            return ownerTable + "." + column(field);
        }
        if (!field.id().matches("[A-Za-z0-9_-]{1,80}")) {
            throw new BizException(ResultEnum.PARAM_ERROR, "引用字段标识无效");
        }
        return "ARRAY(SELECT ref.target_id::text FROM " + relationTable(ownerTable) + " ref WHERE ref.owner_id = " + ownerTable
                + ".id AND ref.field_id = '" + field.id() + "' ORDER BY ref.sort)";
    }

    /** 只去掉返回列的长度和精度修饰，避免扩容改变 PostgreSQL 已预编译的结果类型。筛选和排序仍用原表达式。 */
    static String projection(Field field, String expression, String alias) {
        String value = switch (field.type()) {
            case "TEXT" -> "CAST(" + expression + " AS text)";
            case "DECIMAL" -> "CAST(" + expression + " AS numeric)";
            default -> expression;
        };
        return value + " AS " + alias;
    }

    static String columns(String ownerTable, List<Field> fields) {
        return fields.stream().map(field -> ", " + projection(field, expression(ownerTable, field), column(field))).collect(Collectors.joining());
    }

    static List<Object> parameters(Section entity, Map<String, Object> values) {
        if (values == null || values.size() != entity.fields().size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请提交完整的单据字段");
        }
        var result = new ArrayList<>();
        for (var field : entity.fields()) {
            if (!values.containsKey(field.key())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "缺少单据字段：" + field.name());
            }
            if (relation(field)) {
                continue;
            }
            Object value = values.get(field.key());
            // 调用方执行字段业务校验。数据库接收类型化参数，保留显式清空、零和 false。
            result.add(parameter(field, value));
        }
        return result;
    }

    static Object parameter(Field field, Object value) {
        return value == null ? null : switch (field.type()) {
            case "TEXT", "ENUM" -> (String) value;
            case "MULTI_ENUM" -> new SqlArrayValue("text", ((List<?>) value).toArray());
            case "INTEGER", "BASIC", "USER", "ORG", "REFERENCE" -> Long.valueOf((String) value);
            case "DECIMAL" -> new BigDecimal((String) value);
            case "DATE" -> LocalDate.parse((String) value);
            case "DATETIME" -> BusinessTime.parse((String) value);
            case "BOOLEAN" -> (Boolean) value;
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "不支持该单据字段类型");
        };
    }

    static BillPage.Item header(ResultSet result, int index) throws SQLException {
        return new BillPage.Item(result.getLong("id"), result.getInt("version"), result.getString("number"),
                result.getObject("biz_date", LocalDate.class), result.getString("bill_status"));
    }

    static BillRecordVO masterRecord(BillDefinitionForm model, ResultSet result, Map<String, Object> values) throws SQLException {
        Long parentId = model.masterData().tree() ? result.getObject("parent_id", Long.class) : null;
        return new BillRecordVO(result.getLong("id"), result.getInt("version"), result.getString("number"),
                null, null, values, Map.of(), Map.of(), null, result.getBoolean("enabled"), parentId);
    }

    static Map<String, Object> read(ResultSet result, List<Field> fields) throws SQLException {
        Map<String, Object> values = new LinkedHashMap<>();
        for (var field : fields) {
            values.put(field.key(), readValue(result, field, field.column()));
        }
        return values;
    }

    static Object readValue(ResultSet result, Field field, String columnAlias) throws SQLException {
        Object value = switch (field.type()) {
            case "BOOLEAN" -> result.getObject(columnAlias, Boolean.class);
            case "DATE" -> result.getObject(columnAlias, LocalDate.class);
            case "DATETIME" -> result.getObject(columnAlias, LocalDateTime.class);
            case "DECIMAL" -> result.getBigDecimal(columnAlias);
            case "MULTI_ENUM", "MULTI_REFERENCE" -> {
                var array = result.getArray(columnAlias);
                if (array == null) {
                    yield List.of();
                }
                try {
                    yield Arrays.stream((String[]) array.getArray()).toList();
                } finally {
                    array.free();
                }
            }
            default -> result.getString(columnAlias);
        };
        if (value instanceof BigDecimal amount) {
            return amount.toPlainString();
        }
        if (value instanceof LocalDateTime time) {
            return BusinessTime.format(time);
        }
        return value instanceof LocalDate date ? date.toString() : value;
    }
}
