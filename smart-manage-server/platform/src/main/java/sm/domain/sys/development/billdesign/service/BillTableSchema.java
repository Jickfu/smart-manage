package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.development.billdesign.contract.BillEvolution.Step;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.common.PublicationLimits;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillTableFields.column;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relation;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relationTable;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relations;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;
import static sm.domain.sys.development.billdesign.service.BillTableFields.type;

/** 单据安装器。旧定义只来自已发布快照，绝不接管目标环境里同名的其他表。 */
final class BillTableSchema {
    private final JdbcTemplate jdbc;

    BillTableSchema(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<String> plan(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        return structureOnly(installed, next, guards).stream().map(Step::description).toList();
    }

    /** 仅做表结构安装的调用方没有数据处理授权，存在空值时必须由带声明的发布事务处理。 */
    private List<Step> structureOnly(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        var changes = changes(installed, next, guards);
        for (var change : changes) {
            if ("REQUIRED".equals(change.kind()) && BillBackfill.scope(installed, change.sectionId(), change.fieldId()).count(jdbc) > 0) {
                throw conflict("已有数据的实体不能直接增加必填约束，请先核对存量数据：" + change.name());
            }
        }
        return changes;
    }

    static List<String> physicalNames(BillDefinitionForm definition) {
        var names = new ArrayList<String>();
        for (var entity : definition.entities()) {
            String name = table(definition, entity);
            names.add(name);
            if (isHead(entity)) {
                names.add("public." + ownerIndex(entity));
            }
            if (relations(entity)) {
                names.add(relationTable(name));
            }
        }
        return names.stream().sorted().toList();
    }

    void install(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        lock(installed, next);
        var steps = structureOnly(installed, next, guards);
        prepareColumns(next, steps);
        finish(next, steps);
    }

    void lock(BillDefinitionForm installed, BillDefinitionForm next) {
        // 改名必须同时保护新旧名称。事务级超时不改变连接池中下一位使用者的设置。
        PublicationLimits.limitLockWait(jdbc);
        var names = new TreeSet<>(physicalNames(next));
        if (installed != null) {
            names.addAll(physicalNames(installed));
        }
        for (String name : names) {
            jdbc.queryForObject("SELECT pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))", Object.class, name);
        }
        if (installed != null && !installed.equals(next)) {
            for (String name : physicalNames(installed)) {
                if (name.startsWith("public.t_") && exists(name)) {
                    jdbc.execute("LOCK TABLE " + name + " IN SHARE ROW EXCLUSIVE MODE");
                }
            }
        }
    }

    private static String statusCheck(BillDefinitionForm definition) {
        return definition.workflowEnabled() ? "CHECK (bill_status IN ('A', 'B', 'C'))" : "CHECK (bill_status IN ('A', 'B'))";
    }

    static String statusDescription(BillDefinitionForm definition) {
        return definition.workflowEnabled() ? "单据状态：A暂存，B已提交，C已审核" : "单据状态：A暂存，B已提交";
    }

    List<Step> changes(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        return new BillSchemaChanges(jdbc, this).changes(installed, next, guards);
    }

    void prepareColumns(BillDefinitionForm next, List<Step> steps) {
        // 不从浏览器反序列化执行指令。只执行由已校验的实体和字段重新生成的计划。
        var sections = next.entities().stream().collect(Collectors.toMap(Section::id, Function.identity()));
        for (Step operation : steps) {
            var entity = sections.get(operation.sectionId());
            String name = table(next, entity);
            var field = operation.fieldId() == null ? null : BillFieldChecks.find(entity, operation.fieldId());
            String alter = "ALTER TABLE " + name;
            switch (operation.kind()) {
                case "CREATE_TABLE" -> {
                    jdbc.execute(createTable(next, entity));
                    if (isHead(entity)) {
                        jdbc.execute("CREATE INDEX " + ownerIndex(entity) + " ON " + name + " " + ownerColumns(next));
                    }
                    comment("TABLE " + name, entity.name());
                    columns(next, entity).forEach((key, value) -> comment("COLUMN " + name + "." + key, value.label()));
                }
                case "CREATE_RELATION" -> {
                    String target = relationTable(name);
                    jdbc.execute("CREATE TABLE " + target + " (" + declarations(referenceColumns())
                            + ", PRIMARY KEY (owner_id, field_id, target_id), UNIQUE (owner_id, field_id, sort), FOREIGN KEY (owner_id) REFERENCES " + name + " (id) ON DELETE CASCADE)");
                    comment("TABLE " + target, entity.name() + "多选引用");
                    referenceColumns().forEach((key, value) -> comment("COLUMN " + target + "." + key, value.label()));
                }
                case "RENAME_TABLE" -> {
                    String from = "public." + operation.before();
                    jdbc.execute("ALTER TABLE " + from + " RENAME TO " + entity.tableName());
                    if (isHead(entity)) {
                        jdbc.execute("ALTER INDEX public.idx_" + operation.before() + "_owner RENAME TO " + ownerIndex(entity));
                    }
                    if (relations(entity) && steps.stream().noneMatch(item -> item.sectionId().equals(entity.id()) && "CREATE_RELATION".equals(item.kind()))) {
                        jdbc.execute("ALTER TABLE " + relationTable(from) + " RENAME TO " + relationTable(entity.tableName()));
                    }
                }
                case "RENAME_COLUMN" -> jdbc.execute(alter + " RENAME COLUMN \"" + operation.before() + "\" TO " + column(field));
                case "ADD_COLUMN" -> {
                    jdbc.execute(alter + " ADD COLUMN " + column(field) + " " + type(field));
                    comment("COLUMN " + name + "." + column(field), field.name());
                }
                case "COMMENT" -> {
                    if (field != null) {
                        comment("COLUMN " + name + "." + column(field), field.name());
                    } else {
                        comment("TABLE " + name, entity.name());
                        if (relations(entity) && exists(relationTable(name))) {
                            comment("TABLE " + relationTable(name), entity.name() + "多选引用");
                        }
                    }
                }
                case "WIDEN" -> jdbc.execute(alter + " ALTER COLUMN " + column(field) + " TYPE " + type(field));
                case "APPROVAL" -> {
                    String constraint = jdbc.queryForObject("SELECT pg_catalog.quote_ident(conname) FROM pg_catalog.pg_constraint WHERE conrelid=pg_catalog.to_regclass(?) AND contype='c'", String.class, name);
                    jdbc.execute(alter + " DROP CONSTRAINT " + constraint + ", ADD " + statusCheck(next));
                    comment("COLUMN " + name + ".bill_status", statusDescription(next));
                }
                case "REQUIRED" -> {
                    // 数据处理完后由 finish 统一收紧。
                }
                default -> throw new IllegalStateException("未知的结构变更");
            }
        }
    }

    void finish(BillDefinitionForm next, List<Step> steps) {
        var sections = next.entities().stream().collect(Collectors.toMap(Section::id, Function.identity()));
        for (Step step : steps) {
            if ("REQUIRED".equals(step.kind())) {
                var entity = sections.get(step.sectionId());
                var field = BillFieldChecks.find(entity, step.fieldId());
                // 多选资料存于关系表，保存必填由业务校验保证，所属表没有对应的物理列。
                if (!relation(field)) {
                    jdbc.execute("ALTER TABLE " + table(next, entity) + " ALTER COLUMN " + column(field) + " SET NOT NULL");
                }
            }
        }
        verify(next);
    }

    private void comment(String target, String text) {
        // PostgreSQL COMMENT 不接收占位符，备注内容先由服务端转换为完整的安全字面量。
        String literal = jdbc.queryForObject("SELECT pg_catalog.quote_literal(CAST(? AS text))", String.class, text);
        jdbc.execute("COMMENT ON " + target + " IS " + literal);
    }

    private String createTable(BillDefinitionForm definition, Section entity) {
        String name = table(definition, entity);
        String fields = declarations(columns(definition, entity));
        if (definition.hasMasterData()) {
            return "CREATE TABLE " + name + " (" + fields + ", " + String.join(", ", masterDataKeys(definition, name)) + ")";
        }
        String constraints = isHead(entity)
                ? "UNIQUE (org_id, number), " + statusCheck(definition)
                : "UNIQUE (parent_id, sort), FOREIGN KEY (parent_id) REFERENCES " + table(definition, definition.entities().getFirst()) + " (id)";
        if (entity.parentEntryId() != null) {
            // 聚合统一保存，删除时先移除父行、再处理子表，事务结束前必须全部满足外键。
            constraints += ", FOREIGN KEY (parent_row_id) REFERENCES " + entryOwner(definition, entity) + "(id) DEFERRABLE INITIALLY DEFERRED";
        }
        return "CREATE TABLE " + name + " (" + fields + ", PRIMARY KEY (id), " + constraints + ")";
    }

    private static List<String> masterDataKeys(BillDefinitionForm definition, String name) {
        var keys = new ArrayList<>(List.of("PRIMARY KEY (id)", definition.masterData().global() ? "UNIQUE (number)" : "UNIQUE (org_id, number)"));
        if (definition.masterData().tree()) {
            // 上下级必须属于同一组织。外键兜住跨组织误写，深层环由维护事务在锁内检查。
            keys.add("UNIQUE (org_id, id)");
            keys.add("FOREIGN KEY (org_id, parent_id) REFERENCES " + name + "(org_id, id)");
        }
        return keys;
    }

    private static String ownerColumns(BillDefinitionForm definition) {
        if (!definition.hasMasterData()) {
            return "(org_id, create_user, id DESC)";
        }
        return switch (definition.masterData().structure()) {
            case "TREE" -> "(org_id, parent_id, id DESC)";
            case "GROUPED" -> "(" + column(MasterDataHierarchy.groupField(definition)) + ", org_id, id DESC)";
            default -> "(org_id, id DESC)";
        };
    }

    private static String declarations(Map<String, Column> columns) {
        return columns.entrySet().stream().map(entry -> entry.getKey() + " " + entry.getValue().shape().ddl()).collect(Collectors.joining(", "));
    }

    static Map<String, Column> referenceColumns() {
        Map<String, Column> fields = new LinkedHashMap<>();
        fields.put("owner_id", new Column("bigint", "单头或分录行ID"));
        fields.put("field_id", new Column("character varying(80)", "字段稳定标识"));
        fields.put("target_id", new Column("bigint", "引用目标ID"));
        fields.put("sort", new Column("integer", "选择顺序"));
        return fields;
    }

    static Map<String, Column> columns(BillDefinitionForm definition, Section entity) {
        Map<String, Column> columns = new LinkedHashMap<>();
        columns.put("id", new Column("bigint", "ID"));
        if (isHead(entity)) {
            columns.put("number", new Column(definition.hasMasterData() ? "character varying(64)" : "character varying(100)", "编码"));
            columns.put("org_id", new Column("bigint", "所属组织ID"));
            if (definition.hasMasterData()) {
                columns.put("enabled", new Column(new Shape("boolean", true, "true"), "启用状态"));
                if (definition.masterData().tree()) {
                    columns.put("parent_id", new Column(new Shape("bigint", false, null), "上级资料ID"));
                }
            } else {
                columns.put("biz_date", new Column("date", "业务日期"));
                columns.put("bill_status", new Column(new Shape("character(1)", true, "'A'::bpchar"), statusDescription(definition)));
            }
            columns.put("version", new Column(new Shape("integer", true, "0"), "乐观锁版本"));
        } else {
            columns.put("parent_id", new Column("bigint", "主单ID"));
            if (entity.parentEntryId() != null) {
                columns.put("parent_row_id", new Column("bigint", "所属父分录行ID"));
            }
            columns.put("sort", new Column("integer", "行序号"));
        }
        for (Field field : entity.fields()) {
            if (relation(field)) {
                continue;
            }
            if (columns.put(column(field), new Column(new Shape(type(field), required(field), null), field.name())) != null) {
                throw conflict("单据列名重复：" + field.column());
            }
        }
        columns.put("create_time", new Column("timestamp without time zone", "创建时间"));
        columns.put("update_time", new Column("timestamp without time zone", "更新时间"));
        columns.put("create_user", new Column("bigint", "创建人"));
        columns.put("update_user", new Column("bigint", "修改人"));
        return columns;
    }

    void verify(BillDefinitionForm installed) {
        for (Section entity : installed.entities()) {
            String name = table(installed, entity);
            verifyColumns(name, columns(installed, entity));
            String parent = table(installed, installed.entities().getFirst());
            verifyKeys(parent, name, keys(installed, entity), entryOwner(installed, entity));
            if (isHead(entity)) {
                verifyOwnerIndex(installed, entity, name);
            }
            if (relations(entity)) {
                verifyColumns(relationTable(name), referenceColumns());
                verifyKeys(name, relationTable(name), referenceKeys(entity), name);
            }
        }
    }

    static String entryOwner(BillDefinitionForm model, Section entity) {
        return table(model, entity.parentEntryId() == null ? model.entities().getFirst() : BillEntryLinks.parent(model, entity));
    }

    static Set<String> keys(BillDefinitionForm installed, Section entity) {
        if (entity.parentEntryId() != null) {
            return Set.of("PRIMARY KEY (id)", "UNIQUE (parent_id, sort)", "FOREIGN KEY (parent_id) REFERENCES " + installed.entities().getFirst().tableName() + "(id)",
                    "FOREIGN KEY (parent_row_id) REFERENCES " + BillEntryLinks.parent(installed, entity).tableName() + "(id) DEFERRABLE INITIALLY DEFERRED");
        }
        return installed.hasMasterData()
                ? Set.copyOf(masterDataKeys(installed, entity.tableName()))
                : isHead(entity)
                        ? Set.of("PRIMARY KEY (id)", "UNIQUE (org_id, number)", installed.workflowEnabled()
                                ? "CHECK ((bill_status = ANY (ARRAY['A'::bpchar, 'B'::bpchar, 'C'::bpchar])))"
                                : "CHECK ((bill_status = ANY (ARRAY['A'::bpchar, 'B'::bpchar])))")
                        : Set.of("PRIMARY KEY (id)", "UNIQUE (parent_id, sort)", "FOREIGN KEY (parent_id) REFERENCES " + installed.entities().getFirst().tableName() + "(id)");
    }

    static Set<String> referenceKeys(Section entity) {
        return Set.of("PRIMARY KEY (owner_id, field_id, target_id)", "UNIQUE (owner_id, field_id, sort)", "FOREIGN KEY (owner_id) REFERENCES " + entity.tableName() + "(id) ON DELETE CASCADE");
    }

    private void verifyColumns(String name, Map<String, Column> columns) {
        Map<String, Shape> expected = new HashMap<>();
        columns.forEach((key, value) -> expected.put(key.replace("\"", ""), value.shape()));
        if (!actualColumns(name).equals(expected)) {
            throw conflict("已安装表的实际列与发布版本不一致：" + name);
        }
    }

    Map<String, Shape> actualColumns(String name) {
        Map<String, Shape> actual = new LinkedHashMap<>();
        // 生成列和标识列也占用物理名称。保留非普通列的标记，使额外列和同名替换在预检及对照中都可见。
        jdbc.query("""
                    SELECT attribute.attname, pg_catalog.format_type(attribute.atttypid, attribute.atttypmod)
                           || CASE WHEN attribute.attgenerated <> '' THEN ' GENERATED'
                                   WHEN attribute.attidentity <> '' THEN ' IDENTITY' ELSE '' END,
                           attribute.attnotnull, pg_catalog.pg_get_expr(defaults.adbin, defaults.adrelid)
                    FROM pg_catalog.pg_class relation
                    JOIN pg_catalog.pg_attribute attribute ON attribute.attrelid = relation.oid
                    LEFT JOIN pg_catalog.pg_attrdef defaults ON defaults.adrelid = relation.oid AND defaults.adnum = attribute.attnum
                    WHERE relation.oid = pg_catalog.to_regclass(?) AND relation.relkind = 'r' AND NOT relation.relispartition
                      AND attribute.attnum > 0 AND NOT attribute.attisdropped ORDER BY attribute.attnum
                    """, row -> {
            actual.put(row.getString(1), new Shape(row.getString(2), row.getBoolean(3), row.getString(4)));
        }, name);
        return actual;
    }

    private void verifyKeys(String parent, String name, Set<String> expected, String entryOwner) {
        var constraints = actualKeys(parent, name, entryOwner);
        if (constraints.size() != expected.size() || !expected.containsAll(constraints)) {
            throw conflict("已安装表的实际约束与发布版本不一致：" + name);
        }
    }

    List<String> actualKeys(String parent, String name, String entryOwner) {
        // PostgreSQL 18 起非空约束也进入 pg_constraint。已验证的非空性由 verifyColumns 核对，未验证的仍属结构漂移。
        return jdbc.queryForList("""
                SELECT CASE WHEN contype = 'f' AND confrelid NOT IN (pg_catalog.to_regclass(?),pg_catalog.to_regclass(?)) THEN 'foreign table mismatch'
                            WHEN contype = 'f' THEN replace(pg_catalog.pg_get_constraintdef(oid), 'REFERENCES public.', 'REFERENCES ')
                            ELSE pg_catalog.pg_get_constraintdef(oid) END
                FROM pg_catalog.pg_constraint WHERE conrelid = pg_catalog.to_regclass(?)
                  AND (contype <> 'n' OR NOT convalidated)
                """, String.class, parent, entryOwner, name);
    }

    private void verifyOwnerIndex(BillDefinitionForm installed, Section entity, String name) {
        if (!ownerDefinition(installed, entity).equals(actualIndex(name, ownerIndex(entity)))) {
            throw conflict("单据查询索引缺失或与发布版本不一致：" + name);
        }
    }

    static String ownerDefinition(BillDefinitionForm installed, Section entity) {
        // PostgreSQL 反查索引时仅为保留字保留双引号。业务字段列名已经过小写标识符校验。
        return ("CREATE INDEX " + ownerIndex(entity) + " ON " + table(installed, entity) + " USING btree " + ownerColumns(installed)).replace("\"", "");
    }

    String actualIndex(String name, String index) {
        return jdbc.queryForList("""
                    SELECT pg_catalog.pg_get_indexdef(indexrelid) FROM pg_catalog.pg_index
                    WHERE indrelid = pg_catalog.to_regclass(?) AND indexrelid = pg_catalog.to_regclass(?) AND indisvalid
                    """, String.class, name, "public." + index).stream().findFirst().map(value -> value.replace("\"", "")).orElse(null);
    }

    boolean exists(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_catalog.to_regclass(?) IS NOT NULL", Boolean.class, name));
    }

    static String ownerIndex(Section entity) {
        return "idx_" + entity.tableName() + "_owner";
    }

    static boolean isHead(Section entity) {
        return "head".equals(entity.key());
    }

    static boolean required(Field field) {
        return Boolean.TRUE.equals(field.required());
    }

    static BizException conflict(String reason) {
        return new BizException(ResultEnum.DATA_CONFLICT, reason);
    }

    record Shape(String type, boolean required, String defaultValue) {
        String ddl() {
            return type + (required ? " NOT NULL" : "") + (defaultValue == null ? "" : " DEFAULT " + defaultValue);
        }
    }

    record Column(Shape shape, String label) {
        Column(String type, String label) {
            this(new Shape(type, true, null), label);
        }
    }

}
