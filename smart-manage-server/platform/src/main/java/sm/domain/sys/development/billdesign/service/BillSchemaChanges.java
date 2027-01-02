package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;

import sm.domain.sys.development.billdesign.contract.BillEvolution.Step;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;

import static sm.domain.sys.development.billdesign.service.BillTableFields.column;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relation;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relationTable;
import static sm.domain.sys.development.billdesign.service.BillTableFields.relations;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;
import static sm.domain.sys.development.billdesign.service.BillTableFields.type;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.conflict;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.isHead;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.ownerIndex;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.physicalNames;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.required;
import static sm.domain.sys.development.billdesign.service.BillTableSchema.statusDescription;

/** 从已安装快照推导无损操作，拒绝推测字段来源。只读计划与数据库执行器分离。 */
record BillSchemaChanges(JdbcTemplate jdbc, BillTableSchema schema) {
    List<Step> changes(BillDefinitionForm installed, BillDefinitionForm next, List<BillPublicationGuard> guards) {
        Map<String, Section> previous = new HashMap<>();
        if (installed != null) {
            MasterDataChecks.compatible(installed, next);
            if (!installed.objectKey().equals(next.objectKey()) || !installed.entities().getFirst().id().equals(next.entities().getFirst().id())) {
                throw conflict("不能更换已安装单据的身份或主实体");
            }
            schema.verify(installed);
            installed.entities().forEach(entity -> previous.put(entity.id(), entity));
        }
        List<Step> changes = new ArrayList<>();
        var physical = physicalNames(next);
        if (new HashSet<>(physical).size() != physical.size()) {
            throw conflict("物理表、关系表或索引重名");
        }
        if (installed != null) {
            // 旧表在改名后也不能立即被另一个实体接管。
            for (Section entity : next.entities()) {
                Section old = previous.get(entity.id());
                if (old != null && !old.tableName().equals(entity.tableName())) {
                    rename(installed, old, entity, changes);
                }
            }
        }
        for (Section entity : next.entities()) {
            String name = table(next, entity);
            Section old = previous.remove(entity.id());
            if (old == null) {
                if (schema.exists(name)) {
                    throw conflict("同名数据库对象已存在：" + name);
                }
                if (isHead(entity) && schema.exists("public." + ownerIndex(entity))) {
                    throw conflict("单据查询索引名称已被占用：" + ownerIndex(entity));
                }
                changes.add(step(entity, null, "CREATE_TABLE", null, name, "创建表 " + name + "（" + entity.name() + "）"));
            } else {
                if (!Objects.equals(old.parentEntryId(), entity.parentEntryId())) {
                    throw conflict("已发布分录不能更换父实体，请新增分录：" + entity.name());
                }
                upgrade(installed, name, old, entity, changes);
                if (isHead(entity) && installed.workflowEnabled() != next.workflowEnabled()) {
                    changes.add(step(entity, null, "APPROVAL", statusDescription(installed), statusDescription(next), (next.workflowEnabled() ? "启用" : "关闭") + "提交审批 " + name));
                }
                BillDraftCompatibility.verify(jdbc, installed, next, old, entity, guards);
            }
            if (relations(entity)) {
                String target = relationTable(name);
                if (old == null || !relations(old)) {
                    if (schema.exists(target)) {
                        throw conflict("多选引用关系表名已占用：" + target);
                    }
                    changes.add(step(entity, null, "CREATE_RELATION", null, target, "创建多选引用关系表 " + target));
                }
            }
        }
        if (!previous.isEmpty()) {
            throw conflict("普通发布不允许移除已安装的单据实体");
        }
        return changes;
    }

    private static Step step(Section section, Field field, String kind, String before, String after, String description) {
        return new Step(section.id(), field == null ? null : field.id(), field == null ? section.name() : field.name(),
                field == null ? section.key() : field.key(), section.tableName(), field == null ? null : field.column(), kind, before, after, description, 0, 0, List.of());
    }

    private void rename(BillDefinitionForm installed, Section old, Section entity, List<Step> changes) {
        String original = table(installed, old);
        String target = table(installed, entity);
        if (schema.exists(target) || isHead(old) && schema.exists("public." + ownerIndex(entity)) || relations(old) && schema.exists(relationTable(target))) {
            throw conflict("目标表、索引或关系表已被占用：" + target);
        }
        checkConsumers(installed, original);
        if (relations(old)) {
            checkConsumers(installed, relationTable(original));
        }
        changes.add(step(entity, null, "RENAME_TABLE", old.tableName(), entity.tableName(), "更名 " + original + " 为 " + target));
    }

    /** 视图、外部外键和自定义触发器均可能依赖旧名，普通升级无法确认其可迁移性。 */
    private void checkConsumers(BillDefinitionForm installed, String name) {
        var owned = new SqlArrayValue("text", physicalNames(installed).toArray());
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM pg_catalog.pg_constraint
                WHERE confrelid=pg_catalog.to_regclass(?) AND NOT (conrelid = ANY(SELECT pg_catalog.to_regclass(item) FROM unnest(?::text[]) item)))
                OR EXISTS(SELECT 1 FROM pg_catalog.pg_depend WHERE refclassid='pg_class'::regclass
                    AND refobjid=pg_catalog.to_regclass(?) AND classid='pg_rewrite'::regclass)
                OR EXISTS(SELECT 1 FROM pg_catalog.pg_trigger WHERE tgrelid=pg_catalog.to_regclass(?) AND NOT tgisinternal)
            """, Boolean.class, name, owned, name, name))) {
            throw conflict("表存在外部依赖，请先处理后再更名：" + name);
        }
    }

    /** 扩容执行 ALTER COLUMN TYPE。只核对实际引用这些列的依赖，其他列上的视图、触发器和策略不影响扩容。 */
    private boolean hasTypeDependency(String name, List<String> columns) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM pg_catalog.pg_depend dependency
                JOIN pg_catalog.pg_attribute attribute
                    ON attribute.attrelid=dependency.refobjid AND attribute.attnum=dependency.refobjsubid
                WHERE dependency.refclassid='pg_class'::regclass AND dependency.refobjid=pg_catalog.to_regclass(?)
                    AND dependency.classid IN ('pg_rewrite'::regclass,'pg_trigger'::regclass,'pg_policy'::regclass)
                    AND NOT attribute.attisdropped AND attribute.attname::text=ANY(?::text[]))
            """, Boolean.class, name, new SqlArrayValue("text", columns.toArray())));
    }

    private void upgrade(BillDefinitionForm installed, String name, Section old, Section entity, List<Step> changes) {
        if (!old.key().equals(entity.key())) {
            throw conflict("不能更改已安装实体的业务键：" + old.name());
        }
        if (!old.name().equals(entity.name())) {
            changes.add(step(entity, null, "COMMENT", old.name(), entity.name(), "更新表备注 " + name));
        }
        Map<String, Field> previous = new HashMap<>();
        old.fields().forEach(field -> previous.put(field.id(), field));
        Set<String> occupied = old.fields().stream().map(Field::column).collect(Collectors.toSet());
        boolean renameColumn = false;
        List<String> widened = new ArrayList<>();
        for (Field field : entity.fields()) {
            String path = name + "." + column(field);
            Field original = previous.remove(field.id());
            if (original == null) {
                if (occupied.contains(field.column())) {
                    throw conflict("新增字段不能占用原字段列名：" + path);
                }
                if (!relation(field)) {
                    changes.add(step(entity, field, "ADD_COLUMN", null, type(field), "新增字段 " + path + "（" + field.name() + "）"));
                }
            } else {
                if (!original.key().equals(field.key()) || !original.type().equals(field.type()) || !Objects.equals(original.category(), field.category())
                        || !Objects.equals(original.target(), field.target()) || !Objects.equals(BillObjectRefChecks.objectKey(original), BillObjectRefChecks.objectKey(field))
                        || required(original) && !required(field) || relation(original) && (!original.column().equals(field.column()) || required(field) != required(original))) {
                    throw conflict("不能更改已安装字段的业务键、类型、引用目标、资料分类或放宽必填性：" + original.name());
                }
                if (relation(field)) {
                    continue;
                }
                if (!original.column().equals(field.column())) {
                    if (occupied.contains(field.column())) {
                        throw conflict("目标列名已被占用：" + path);
                    }
                    renameColumn = true;
                    changes.add(step(entity, field, "RENAME_COLUMN", original.column(), field.column(), "更名字段 " + original.column() + " 为 " + path));
                }
                if (original.options() != null && !original.options().isEmpty()) {
                    var values = field.options().stream().map(BillDefinitionForm.Choice::value).collect(Collectors.toSet());
                    if (!original.options().stream().allMatch(choice -> values.contains(choice.value()))) {
                        throw conflict("不能删除或更换已发布枚举值，可停用旧选项：" + original.name());
                    }
                }
                if (!type(original).equals(type(field))) {
                    if (!wider(original, field)) {
                        throw conflict("不能缩短文本或减少金额整数位、小数位：" + original.name());
                    }
                    widened.add(original.column());
                    changes.add(step(entity, field, "WIDEN", type(original), type(field), "扩大字段容量 " + path + " 至 " + type(field)));
                }
                if (!original.name().equals(field.name())) {
                    changes.add(step(entity, field, "COMMENT", original.name(), field.name(), "更新字段备注 " + path));
                }
            }
            if (required(field) && (original == null || !required(original))) {
                changes.add(step(entity, field, "REQUIRED", "可空", "必填", "查验存量数据并设置保存必填 " + path));
            }
        }
        if (!previous.isEmpty()) {
            throw conflict("普通发布不允许删除已有列或更换字段标识：" + entity.name());
        }
        if (renameColumn && old.tableName().equals(entity.tableName())) {
            checkConsumers(installed, name);
        }
        // 同时改名和扩容时也须按原表、原列核对类型依赖。更名检查不涵盖行级安全策略。
        var originalName = table(installed, old);
        if (!widened.isEmpty() && hasTypeDependency(originalName, widened)) {
            throw conflict("扩容字段被视图、规则、触发器或行级安全策略引用，请先处理后再扩容：" + originalName);
        }
    }

    private static boolean wider(Field old, Field next) {
        if ("TEXT".equals(next.type())) {
            return Objects.requireNonNullElse(next.maxLength(), 255) >= Objects.requireNonNullElse(old.maxLength(), 255);
        }
        int from = Objects.requireNonNullElse(old.scale(), 2);
        int to = Objects.requireNonNullElse(next.scale(), 2);
        return "DECIMAL".equals(next.type()) && to >= from && Objects.requireNonNullElse(next.precision(), 16) - to >= Objects.requireNonNullElse(old.precision(), 16) - from;
    }

}
