package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.system.bill.StandardBillStatus;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 发布前比较暂存单据、已有资料在两个版本下的可编辑性。只拦截新增冲突，不执行插件或回填数据。 */
final class BillDraftCompatibility {
    private static final int BATCH_SIZE = 256;

    private record ReferenceScope(long orgId, String fieldName) {
    }

    private record Revision(Section section, boolean strict, String kind, Map<String, Field> fields) {
        static Revision of(Section section, BillDefinitionForm model) {
            Map<String, Field> fields = new LinkedHashMap<>();
            for (var field : section.fields()) {
                var rules = field.rules();
                if (rules != null && rules.sumFieldId() == null && (Boolean.TRUE.equals(rules.readOnly()) || Boolean.TRUE.equals(rules.hidden()) || rules.readOnlyWhen() != null || rules.visibleWhen() != null)) {
                    fields.put(field.id(), field);
                }
            }
            return new Revision(section, model.hasMasterData() || model.operations().contains("submit"), model.hasMasterData() ? "基础资料" : "暂存单据", fields);
        }

        Set<String> locked(Map<String, Object> values) {
            return BillRowRules.lockedFields(section, fields.values(), values);
        }

        BizException conflict(String name) {
            return new BizException(ResultEnum.DATA_CONFLICT, kind + "中“" + section.name() + " / " + name
                    + "”的值不符合新规则且无法修改，请保留可编辑状态，先补录或处理" + kind + "再发布");
        }
    }

    private BillDraftCompatibility() {
    }

    static void verify(JdbcTemplate jdbc, BillDefinitionForm installed, BillDefinitionForm next, Section old, Section section) {
        var before = Revision.of(old, installed);
        var after = Revision.of(section, next);
        // 可编辑的条件来源也会影响解锁能力。例如多选改为至少选一项后，无法再通过清空它解除只读。
        if (after.fields().isEmpty() || old.fields().equals(section.fields()) && before.strict() == after.strict()) {
            return;
        }
        // 按旧结构投影，新增字段自然为空，既不访问尚未创建的列也不取设计默认值。
        var projection = old.fields().stream().filter(field -> before.fields().containsKey(field.id()) || after.fields().containsKey(field.id())).toList();
        String query = draftQuery(installed, old, projection);
        // 在发布事务内按游标分批读取暂存单，批内按所属组织校验引用。
        var referenceJdbc = new NamedParameterJdbcTemplate(jdbc);
        jdbc.query(query, statement -> {
            if (!installed.hasMasterData()) {
                statement.setString(1, StandardBillStatus.SAVED.getValue());
            }
            statement.setFetchSize(BATCH_SIZE);
        }, row -> {
            Map<ReferenceScope, BillReferences.Selections> references = new HashMap<>();
            int count = 0;
            while (row.next()) {
                compare(before, after, BillTableFields.read(row, projection), row.getLong("org_id"), references);
                if (++count % BATCH_SIZE == 0) {
                    validateReferences(referenceJdbc, after, references);
                }
            }
            validateReferences(referenceJdbc, after, references);
            return null;
        });
    }

    private static String draftQuery(BillDefinitionForm installed, Section old, List<Field> projection) {
        String head = table(installed, installed.entities().getFirst());
        String source = table(installed, old);
        String columns = projection.stream().map(field -> BillTableFields.expression(source, field) + " AS " + BillTableFields.column(field)).collect(Collectors.joining(", "));
        String query = "SELECT " + head + ".org_id" + (columns.isEmpty() ? "" : ", " + columns) + " FROM " + source;
        if (!source.equals(head)) {
            query += " JOIN " + head + " ON " + head + ".id = " + source + ".parent_id";
        }
        // 资料没有单据状态，停用记录在重新启用后也需要满足新版本的可编辑性约束。
        return query + (installed.hasMasterData() ? "" : " WHERE " + head + ".bill_status = ?") + (columns.isEmpty() ? " LIMIT 1" : "");
    }

    private static void compare(Revision before, Revision after, Map<String, Object> values, long orgId, Map<ReferenceScope, BillReferences.Selections> references) {
        var locked = after.locked(values);
        if (locked.isEmpty()) {
            return;
        }
        var previouslyLocked = before.locked(values);
        for (Field field : after.fields().values()) {
            if (!locked.contains(field.id())) {
                continue;
            }
            Field original = previouslyLocked.contains(field.id()) ? before.fields().get(field.id()) : null;
            if (BillRowRules.blocksUpgrade(after.section(), field, values, after.strict(), locked)
                    && (original == null || !BillRowRules.blocksUpgrade(before.section(), original, values, before.strict(), previouslyLocked))) {
                throw after.conflict(field.name());
            }
            if (BillReferenceSource.target(field) == null || BillValues.empty(values.get(field.key()))) {
                continue;
            }
            if (field.objectRef() != null) {
                // 管理员不能代表所有持有人复核目标权限。锁定的旧引用只允许移除过滤或沿用原有取值条件。
                if (!preservesObjectFilter(original, field, previouslyLocked, locked)) {
                    throw after.conflict(field.name());
                }
                continue;
            }
            if (!after.strict()) {
                continue;
            }
            Filter filter = fixedFilter(field, locked);
            if (before.strict() && original != null && (filter == null || Objects.equals(filter, fixedFilter(original, previouslyLocked)))) {
                continue;
            }
            var scope = new ReferenceScope(orgId, field.name());
            if (!references.computeIfAbsent(scope, ignored -> new BillReferences.Selections()).add(after.section(), field, filter, values, null)) {
                throw after.conflict(field.name());
            }
        }
    }

    private static boolean preservesObjectFilter(Field original, Field field, Set<String> previouslyLocked, Set<String> locked) {
        if (original == null) {
            return false;
        }
        // 仅末级也会缩小候选范围。即使没有普通过滤条件，已锁定的上级值也无法由用户重新选择。
        if (Boolean.TRUE.equals(field.objectRef().leafOnly()) && !Boolean.TRUE.equals(original.objectRef().leafOnly())) {
            return false;
        }
        var filter = field.rules().filter();
        if (filter == null) {
            return true;
        }
        if (!filter.equals(original.rules().filter()) || filter.fieldId() != null && locked.contains(filter.fieldId()) && !previouslyLocked.contains(filter.fieldId())) {
            return false;
        }
        // “名称”可指向单号或一个单头文本字段，修改它会改变相同过滤表达式的实际含义。
        return !"name".equals(filter.attribute()) || Objects.equals(original.objectRef().nameFieldId(), field.objectRef().nameFieldId());
    }

    /** 过滤来源仍可编辑时，用户可以通过修改来源解除限制，预检仅核对引用本身的有效性。 */
    private static Filter fixedFilter(Field field, Set<String> locked) {
        Filter filter = field.rules().filter();
        return filter != null && filter.fieldId() != null && !locked.contains(filter.fieldId()) ? null : filter;
    }

    private static void validateReferences(NamedParameterJdbcTemplate jdbc, Revision after, Map<ReferenceScope, BillReferences.Selections> references) {
        references.forEach((scope, selections) -> selections.validate(jdbc, scope.orgId(), () -> after.conflict(scope.fieldName())));
        references.clear();
    }
}
