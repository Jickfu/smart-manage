package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 只读引用提供方白名单。应用仅公开启用领域下的有效应用编码和名称，代码登记不会自动取得引用能力。 */
record BillReferenceSource(String type, String category, BillObjectRef objectRef) {
    private static final Set<String> TARGETS = Set.of("USER", "ORG", "BASIC", "APP", "BILL");
    private static final String USERS = """
        SELECT person.id, person.number, person.name FROM t_sys_user person
        WHERE person.enabled AND EXISTS (
            SELECT 1 FROM t_sys_user_assignment job JOIN t_sys_org org ON org.id=job.org_id
            WHERE job.user_id=person.id AND org.enabled AND NOT org.archived AND org.id=:org
        )
        """;
    private static final String BASIC_ITEMS = """
        WITH RECURSIVE valid AS (
            SELECT item.id, item.number, item.name, item.is_leaf, item.category_id
            FROM t_sys_basic_data_item item JOIN t_sys_basic_data_category category ON category.id=item.category_id
            WHERE item.enabled AND category.enabled AND category.number=:category AND item.parent_id IS NULL
            UNION ALL
            SELECT item.id, item.number, item.name, item.is_leaf, item.category_id FROM t_sys_basic_data_item item
            JOIN valid parent ON parent.id=item.parent_id AND parent.category_id=item.category_id WHERE item.enabled
        )
        SELECT id, number, name FROM valid WHERE is_leaf
        """;

    static boolean supports(String target) {
        return TARGETS.contains(target);
    }

    static String target(Field field) {
        return switch (field.type()) {
            case "BASIC", "USER", "ORG" -> field.type();
            case "REFERENCE", "MULTI_REFERENCE" -> field.target();
            default -> null;
        };
    }

    static BillReferenceSource of(Field field) {
        String type = target(field);
        check(type != null && supports(type), "请选择已公开的引用字段");
        return new BillReferenceSource(type, "BASIC".equals(type) ? field.category() : null, field.objectRef());
    }

    /** 已通过字段校验的同行数值按持久化后的文本参与过滤，避免录入、合计重算与重新打开单据时尾零不同。固定文本不转换。 */
    static String filterValue(Field source, String value) {
        if (value == null) {
            return null;
        }
        return switch (source.type()) {
            case "DECIMAL" -> new BigDecimal(value).setScale(Objects.requireNonNullElse(source.scale(), 2)).toPlainString();
            case "INTEGER" -> Long.valueOf(value).toString();
            default -> value;
        };
    }

    Map<String, Object> params(long orgId) {
        return Map.of("org", orgId, "category", category == null ? "" : category);
    }

    /** 未启用记录只允许从已授权的单据已存引用回显，不作为任意 ID 查询入口。 */
    String query(boolean active) {
        String sql = switch (type) {
            case "USER" -> active ? USERS : "SELECT id, number, name FROM t_sys_user";
            case "ORG" -> "SELECT id, number, name FROM t_sys_org" + (active ? " WHERE enabled AND NOT archived" : "");
            case "APP" -> """
                SELECT app.id, app.number, app.name FROM t_sys_app app JOIN t_sys_domain domain ON domain.id=app.domain_id
                """ + (active ? " WHERE app.enabled AND domain.enabled" : "");
            case "BASIC" -> active ? BASIC_ITEMS : """
                SELECT item.id, item.number, item.name FROM t_sys_basic_data_item item
                JOIN t_sys_basic_data_category category ON category.id=item.category_id WHERE category.number=:category
                """;
            default -> throw new IllegalArgumentException("未知引用");
        };
        return " FROM (" + sql + ") candidate ";
    }

    /** 候选与写入复核共用比较语义。expected 仅为内部占位符或批量参数表的列名。 */
    static String filter(Filter filter, String expected) {
        if (filter == null) {
            return "";
        }
        if ("member".equals(filter.attribute())) {
            // 上游用户仍受当前组织任职限制，禁止传入外部用户 ID 探查任职关系。
            return " AND EXISTS (SELECT 1 FROM t_sys_user_assignment assignment JOIN (" + USERS + ") active ON active.id=assignment.user_id"
                    + " WHERE assignment.org_id=candidate.id AND assignment.user_id::text=" + expected + ")";
        }
        String attribute = switch (filter.attribute()) {
            case "id" -> "candidate.id::text";
            case "name" -> "candidate.name";
            case "number" -> "candidate.number";
            default -> throw new IllegalArgumentException("未知引用属性");
        };
        return switch (filter.operator()) {
            case "EQ" -> " AND " + attribute + "=" + expected;
            case "PREFIX" -> " AND starts_with(" + attribute + "," + expected + ")";
            case "CONTAINS" -> " AND strpos(" + attribute + "," + expected + ")>0";
            default -> throw new IllegalArgumentException("未知筛选方式");
        };
    }
}
