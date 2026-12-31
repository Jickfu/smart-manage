package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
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
        return changes(installed, next, guards).stream().map(Change::description).toList();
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
        // 不同对象可能竞争同一新表名。按固定次序取得事务锁后，在落库前重新计算差异。
        for (String name : physicalNames(next)) {
            jdbc.queryForObject("SELECT pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))", Object.class, name);
        }
        changes(installed, next, guards).forEach(change -> change.apply().run());
        verify(next);
    }

    private List<Change> changes(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        Map<String, Section> previous = new HashMap<>();
        if (installed != null) {
            MasterDataChecks.compatible(installed, next);
            if (!installed.objectKey().equals(next.objectKey()) || !installed.entities().getFirst().id().equals(next.entities().getFirst().id())) {
                throw conflict("不能更换已安装单据的身份或主实体");
            }
            verify(installed);
            installed.entities().forEach(entity -> previous.put(entity.id(), entity));
        }
        List<Change> changes = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (Section entity : next.entities()) {
            String name = table(next, entity);
            if (!names.add(name)) {
                throw conflict("单据内不能重复使用物理表：" + name);
            }
            Section old = previous.remove(entity.id());
            if (old == null) {
                if (exists(name)) {
                    throw conflict("同名数据库对象已存在：" + name);
                }
                if (isHead(entity) && exists("public." + ownerIndex(entity))) {
                    throw conflict("单据查询索引名称已被占用：" + ownerIndex(entity));
                }
                String create = createTable(next, entity);
                changes.add(new Change("创建表 " + name + "（" + entity.name() + "）", () -> {
                    jdbc.execute(create);
                    if (isHead(entity)) {
                        jdbc.execute("CREATE INDEX " + ownerIndex(entity) + " ON " + name + " " + ownerColumns(next));
                    }
                    comment("TABLE " + name, entity.name());
                    columns(next, entity).forEach((key, value) -> comment("COLUMN " + name + "." + key, value.label()));
                }));
            } else {
                upgrade(name, old, entity, changes);
                if (isHead(entity) && installed.workflowEnabled() != next.workflowEnabled()) {
                    changeApproval(name, next, changes);
                }
                BillDraftCompatibility.verify(jdbc, installed, next, old, entity, guards);
            }
            if (relations(entity)) {
                String target = relationTable(name);
                if (!names.add(target)) {
                    throw conflict("多选引用关系表与实体表重名：" + target);
                }
                if (old == null || !relations(old)) {
                    if (exists(target)) {
                        throw conflict("多选引用关系表名已占用：" + target);
                    }
                    changes.add(new Change("创建多选引用关系表 " + target, () -> {
                        jdbc.execute("CREATE TABLE " + target + " (" + declarations(referenceColumns())
                                + ", PRIMARY KEY (owner_id, field_id, target_id), UNIQUE (owner_id, field_id, sort), FOREIGN KEY (owner_id) REFERENCES " + name + " (id) ON DELETE CASCADE)");
                        comment("TABLE " + target, entity.name() + "多选引用");
                        referenceColumns().forEach((key, value) -> comment("COLUMN " + target + "." + key, value.label()));
                    }));
                } else if (!old.name().equals(entity.name())) {
                    changes.add(new Change("更新关系表备注 " + target, () -> comment("TABLE " + target, entity.name() + "多选引用")));
                }
            }
        }
        if (!previous.isEmpty()) {
            throw conflict("普通发布不允许移除已安装的单据实体");
        }
        return changes;
    }

    private void changeApproval(String name, BillDefinitionForm next, List<Change> changes) {
        // verify 已核对旧表只有一个状态检查约束。自动命名可能因长表名缩短，由数据库返回转义后的标识符。
        changes.add(new Change((next.workflowEnabled() ? "启用" : "关闭") + "提交审批 " + name, () -> {
            String constraint = jdbc.queryForObject("""
                    SELECT pg_catalog.quote_ident(conname) FROM pg_catalog.pg_constraint
                    WHERE conrelid=pg_catalog.to_regclass(?) AND contype='c'
                    """, String.class, name);
            jdbc.execute("ALTER TABLE " + name + " DROP CONSTRAINT " + constraint + ", ADD " + statusCheck(next));
            comment("COLUMN " + name + ".bill_status", statusDescription(next));
        }));
    }

    private static String statusCheck(BillDefinitionForm definition) {
        return definition.workflowEnabled() ? "CHECK (bill_status IN ('A', 'B', 'C'))" : "CHECK (bill_status IN ('A', 'B'))";
    }

    private static String statusDescription(BillDefinitionForm definition) {
        return definition.workflowEnabled() ? "单据状态：A暂存，B已提交，C已审核" : "单据状态：A暂存，B已提交";
    }

    private void upgrade(String name, Section old, Section entity, List<Change> changes) {
        if (!old.tableName().equals(entity.tableName()) || !old.key().equals(entity.key())) {
            throw conflict("不能更改已安装实体的表名或业务键：" + old.name());
        }
        if (!old.name().equals(entity.name())) {
            changes.add(new Change("更新表备注 " + name, () -> comment("TABLE " + name, entity.name())));
        }
        Map<String, Field> previous = new HashMap<>();
        old.fields().forEach(field -> previous.put(field.id(), field));
        for (Field field : entity.fields()) {
            String key = column(field);
            String path = name + "." + key;
            Field original = previous.remove(field.id());
            if (original == null) {
                if (required(field) && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT FROM " + name + ")", Boolean.class))) {
                    throw conflict("已有数据的实体不能直接新增必填字段：" + field.name());
                }
                if (relation(field)) {
                    // 同一实体的多选引用共享关系表，增加字段无需增加列。
                    continue;
                }
                String alter = "ALTER TABLE " + name + " ADD COLUMN " + key + " " + type(field) + (required(field) ? " NOT NULL" : "");
                changes.add(new Change("新增字段 " + path + "（" + field.name() + "）", () -> {
                    jdbc.execute(alter);
                    comment("COLUMN " + path, field.name());
                }));
                continue;
            }
            if (!original.column().equals(field.column()) || !original.key().equals(field.key())
                    || !original.type().equals(field.type()) || !Objects.equals(original.category(), field.category())
                    || !Objects.equals(original.target(), field.target())
                    || !Objects.equals(BillObjectRefChecks.objectKey(original), BillObjectRefChecks.objectKey(field))
                    || required(original) != required(field)) {
                throw conflict("不能更改已安装字段的业务键、列名、类型、引用目标、资料分类或必填性：" + original.name());
            }
            if (relation(field)) {
                continue;
            }
            if (original.options() != null && !original.options().isEmpty()) {
                var values = field.options().stream().map(BillDefinitionForm.Choice::value).collect(Collectors.toSet());
                if (!original.options().stream().allMatch(choice -> values.contains(choice.value()))) {
                    throw conflict("不能删除或更换已发布枚举值，可停用旧选项：" + original.name());
                }
            }
            if (!type(original).equals(type(field))) {
                if (!"TEXT".equals(field.type()) || Objects.requireNonNullElse(field.maxLength(), 255) < Objects.requireNonNullElse(original.maxLength(), 255)) {
                    throw conflict("不能缩短文本或更改金额精度：" + original.name());
                }
                changes.add(new Change("扩大字段长度 " + path + " 至 " + type(field),
                        () -> jdbc.execute("ALTER TABLE " + name + " ALTER COLUMN " + key + " TYPE " + type(field))));
            }
            if (!original.name().equals(field.name())) {
                changes.add(new Change("更新字段备注 " + path, () -> comment("COLUMN " + path, field.name())));
            }
        }
        if (!previous.isEmpty()) {
            throw conflict("普通发布不允许删除已有列或更换字段标识：" + entity.name());
        }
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

    private static Map<String, Column> referenceColumns() {
        Map<String, Column> fields = new LinkedHashMap<>();
        fields.put("owner_id", new Column("bigint", "单头或分录行ID"));
        fields.put("field_id", new Column("character varying(80)", "字段稳定标识"));
        fields.put("target_id", new Column("bigint", "引用目标ID"));
        fields.put("sort", new Column("integer", "选择顺序"));
        return fields;
    }

    private Map<String, Column> columns(BillDefinitionForm definition, Section entity) {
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

    private void verify(BillDefinitionForm installed) {
        for (Section entity : installed.entities()) {
            String name = table(installed, entity);
            verifyColumns(name, columns(installed, entity));
            String parent = table(installed, installed.entities().getFirst());
            Set<String> keys = installed.hasMasterData()
                    ? Set.copyOf(masterDataKeys(installed, entity.tableName()))
                    : isHead(entity)
                            ? Set.of("PRIMARY KEY (id)", "UNIQUE (org_id, number)", installed.workflowEnabled()
                                    ? "CHECK ((bill_status = ANY (ARRAY['A'::bpchar, 'B'::bpchar, 'C'::bpchar])))"
                                    : "CHECK ((bill_status = ANY (ARRAY['A'::bpchar, 'B'::bpchar])))")
                            : Set.of("PRIMARY KEY (id)", "UNIQUE (parent_id, sort)", "FOREIGN KEY (parent_id) REFERENCES " + installed.entities().getFirst().tableName() + "(id)");
            verifyKeys(parent, name, keys);
            if (isHead(entity)) {
                verifyOwnerIndex(installed, entity, name);
            }
            if (relations(entity)) {
                verifyColumns(relationTable(name), referenceColumns());
                verifyKeys(name, relationTable(name), Set.of("PRIMARY KEY (owner_id, field_id, target_id)", "UNIQUE (owner_id, field_id, sort)", "FOREIGN KEY (owner_id) REFERENCES " + entity.tableName() + "(id) ON DELETE CASCADE"));
            }
        }
    }

    private void verifyColumns(String name, Map<String, Column> columns) {
        Map<String, Shape> expected = new HashMap<>();
        columns.forEach((key, value) -> expected.put(key.replace("\"", ""), value.shape()));
        Map<String, Shape> actual = new HashMap<>();
        jdbc.query("""
                    SELECT attribute.attname, pg_catalog.format_type(attribute.atttypid, attribute.atttypmod),
                           attribute.attnotnull, pg_catalog.pg_get_expr(defaults.adbin, defaults.adrelid)
                    FROM pg_catalog.pg_class relation
                    JOIN pg_catalog.pg_attribute attribute ON attribute.attrelid = relation.oid
                    LEFT JOIN pg_catalog.pg_attrdef defaults ON defaults.adrelid = relation.oid AND defaults.adnum = attribute.attnum
                    WHERE relation.oid = pg_catalog.to_regclass(?) AND relation.relkind = 'r' AND NOT relation.relispartition
                      AND attribute.attnum > 0 AND NOT attribute.attisdropped AND attribute.attgenerated = '' AND attribute.attidentity = ''
                    """, row -> {
            actual.put(row.getString(1), new Shape(row.getString(2), row.getBoolean(3), row.getString(4)));
        }, name);
        if (!actual.equals(expected)) {
            throw conflict("已安装表的实际列与发布版本不一致：" + name);
        }
    }

    private void verifyKeys(String parent, String name, Set<String> expected) {
        // PostgreSQL 18 起非空约束也进入 pg_constraint。已验证的非空性由 verifyColumns 核对，未验证的仍属结构漂移。
        List<String> constraints = jdbc.queryForList("""
                SELECT CASE WHEN contype = 'f' AND confrelid <> pg_catalog.to_regclass(?) THEN 'foreign table mismatch'
                            WHEN contype = 'f' THEN replace(pg_catalog.pg_get_constraintdef(oid), 'REFERENCES public.', 'REFERENCES ')
                            ELSE pg_catalog.pg_get_constraintdef(oid) END
                FROM pg_catalog.pg_constraint WHERE conrelid = pg_catalog.to_regclass(?)
                  AND (contype <> 'n' OR NOT convalidated)
                """, String.class, parent, name);
        if (constraints.size() != expected.size() || !expected.containsAll(constraints)) {
            throw conflict("已安装表的实际约束与发布版本不一致：" + name);
        }
    }

    private void verifyOwnerIndex(BillDefinitionForm installed, Section entity, String name) {
        String index = ownerIndex(entity);
        List<String> indexes = jdbc.queryForList("""
                    SELECT pg_catalog.pg_get_indexdef(indexrelid) FROM pg_catalog.pg_index
                    WHERE indrelid = pg_catalog.to_regclass(?) AND indexrelid = pg_catalog.to_regclass(?) AND indisvalid
                    """, String.class, name, "public." + index);
        // PostgreSQL 反查索引时仅为保留字保留双引号。业务字段列名已经过小写标识符校验。
        String expected = "CREATE INDEX " + index + " ON " + name + " USING btree " + ownerColumns(installed);
        if (indexes.size() != 1 || !indexes.getFirst().replace("\"", "").equals(expected.replace("\"", ""))) {
            throw conflict("单据查询索引缺失或与发布版本不一致：" + name);
        }
    }

    private boolean exists(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_catalog.to_regclass(?) IS NOT NULL", Boolean.class, name));
    }

    private static String ownerIndex(Section entity) {
        return "idx_" + entity.tableName() + "_owner";
    }

    private static boolean isHead(Section entity) {
        return "head".equals(entity.key());
    }

    private static boolean required(Field field) {
        return Boolean.TRUE.equals(field.required());
    }

    private static BizException conflict(String reason) {
        return new BizException(ResultEnum.DATA_CONFLICT, reason);
    }

    private record Shape(String type, boolean required, String defaultValue) {
        String ddl() {
            return type + (required ? " NOT NULL" : "") + (defaultValue == null ? "" : " DEFAULT " + defaultValue);
        }
    }

    private record Column(Shape shape, String label) {
        Column(String type, String label) {
            this(new Shape(type, true, null), label);
        }
    }

    private record Change(String description, Runnable apply) {
    }
}
