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
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;
import sm.system.bill.StandardBillStatus;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 发布前比较暂存单据、已有资料在两个版本下的可编辑性。只拦截新增冲突，不执行插件或回填数据。 */
final class BillDraftCompatibility {
    private static final int BATCH_SIZE = 256;

    private record ReferenceScope(long orgId, String fieldName) {
    }

    private record Draft(long id, long orgId, Map<String, Object> values) {
    }

    private record Revision(Section section, boolean strict, String kind, Map<String, Field> fields, String ownerId, Set<String> accumulators, Map<String, List<BillRuleForm>> guards) {
        static Revision of(Section section, BillDefinitionForm model, Set<String> frozen) {
            var owner = section == model.entities().getFirst() ? BillDataPolicies.owner(model) : null;
            var guards = model.rules() == null
                    ? Map.<String, List<BillRuleForm>>of()
                    : model.rules().stream().filter(BillRuleForm::enabled).collect(Collectors.groupingBy(BillRuleForm::targetId));
            Map<String, Field> fields = new LinkedHashMap<>();
            for (var field : section.fields()) {
                var rules = field.rules();
                boolean restricted = guards.getOrDefault(field.id(), List.of()).stream()
                        .anyMatch(rule -> "LOCK".equals(rule.action()) || "HIDE".equals(rule.action()) || "CHECK".equals(rule.action()));
                boolean conditional = rules != null && rules.sumFieldId() == null
                        && (Boolean.TRUE.equals(rules.readOnly()) || Boolean.TRUE.equals(rules.hidden()) || rules.readOnlyWhen() != null || rules.visibleWhen() != null);
                if (field.equals(owner) || frozen.contains(field.id()) || restricted || conditional) {
                    fields.put(field.id(), field);
                }
            }
            return new Revision(section, model.hasMasterData() || model.operations().contains("submit"), model.hasMasterData() ? "基础资料" : "暂存单据", fields,
                    owner == null ? null : owner.id(), frozen.isEmpty() ? Set.of() : BillAccumulators.eligible(model), guards);
        }

        boolean calculated(Field field) {
            return field != null && (accumulators.contains(field.id()) || field.rules() != null && field.rules().sumFieldId() != null
                    || guards.getOrDefault(field.id(), List.of()).stream().anyMatch(rule -> "ASSIGN".equals(rule.action())));
        }

        Set<String> locked(Map<String, Object> values, Set<String> frozen) {
            var fixed = new HashSet<>(frozen);
            if (ownerId != null) {
                fixed.add(ownerId);
            }
            return BillRowRules.lockedFields(section, fields.values(), values, fixed, guards);
        }

        boolean blocks(Field field, Map<String, Object> values, Set<String> locked) {
            boolean fixed = locked.contains(field.id());
            if (fixed && BillRowRules.blocksUpgrade(section, field, values, strict, locked)) {
                return true;
            }
            // 校验规则的目标仅用于标记错误位置。即使该字段可编辑，若触发条件已经全部固定也无法消除错误。
            boolean missing = fixed && BillValues.empty(values.get(field.key()));
            return guards.getOrDefault(field.id(), List.of()).stream().anyMatch(rule -> ("CHECK".equals(rule.action()) || missing && "REQUIRED".equals(rule.action()))
                    && BillRowRules.fixedMatch(section, rule, values, locked));
        }

        BizException conflict(String name) {
            return new BizException(ResultEnum.DATA_CONFLICT, kind + "中“" + section.name() + " / " + name
                    + "”的值不符合新规则且无法修改，请保留可编辑状态，先补录或处理" + kind + "再发布");
        }
    }

    private BillDraftCompatibility() {
    }

    static void verify(JdbcTemplate jdbc, BillDefinitionForm installed, BillDefinitionForm next, Section old, Section section, List<BillPublicationGuard> guards) {
        // 可编辑的条件来源也会影响解锁能力。例如多选改为至少选一项后，无法再通过清空它解除只读。
        boolean head = !installed.hasMasterData() && section == next.entities().getFirst();
        if (old.fields().equals(section.fields()) && Objects.equals(installed.rules(), next.rules()) && installed.operations().contains("submit") == next.operations().contains("submit")
                && (!head || Objects.equals(BillDataPolicies.owner(installed), BillDataPolicies.owner(next)) && installed.plugins().equals(next.plugins()))) {
            return;
        }
        // 保护设置只对之后的下推生效，旧单可能跨越多个版本。字段并集只用于投影，不能据此判断某张单是否只读。
        Set<String> frozen = head ? guards.stream().flatMap(guard -> guard.frozenFields(installed.objectKey()).stream()).collect(Collectors.toSet()) : Set.of();
        var before = Revision.of(old, installed, frozen);
        var after = Revision.of(section, next, frozen);
        if (after.fields().isEmpty()) {
            return;
        }
        // 按旧结构投影，新增字段自然为空，既不访问尚未创建的列也不取设计默认值。
        var projection = old.fields().stream().filter(field -> before.fields().containsKey(field.id()) || after.fields().containsKey(field.id())).toList();
        String query = draftQuery(installed, old, projection);
        // 在发布事务内按游标分批读取暂存单，批内按所属组织校验引用。
        var referenceJdbc = new NamedParameterJdbcTemplate(jdbc);
        List<BillPublicationGuard> providers = frozen.isEmpty() ? List.of() : guards;
        jdbc.query(query, statement -> {
            if (!installed.hasMasterData()) {
                statement.setString(1, StandardBillStatus.SAVED.getValue());
            }
            statement.setFetchSize(BATCH_SIZE);
        }, row -> {
            var batch = new ArrayList<Draft>(BATCH_SIZE);
            while (row.next()) {
                batch.add(new Draft(row.getLong("id"), row.getLong("org_id"), BillTableFields.read(row, projection)));
                if (batch.size() == BATCH_SIZE) {
                    compareBatch(referenceJdbc, before, after, installed.objectKey(), providers, batch);
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) {
                compareBatch(referenceJdbc, before, after, installed.objectKey(), providers, batch);
            }
            return null;
        });
    }

    private static String draftQuery(BillDefinitionForm installed, Section old, List<Field> projection) {
        String head = table(installed, installed.entities().getFirst());
        String source = table(installed, old);
        String columns = projection.stream().map(field -> BillTableFields.expression(source, field) + " AS " + BillTableFields.column(field)).collect(Collectors.joining(", "));
        String query = "SELECT " + head + ".id, " + head + ".org_id" + (columns.isEmpty() ? "" : ", " + columns) + " FROM " + source;
        if (!source.equals(head)) {
            query += " JOIN " + head + " ON " + head + ".id = " + source + ".parent_id";
        }
        // 资料没有单据状态，停用记录在重新启用后也需要满足新版本的可编辑性约束。
        return query + (installed.hasMasterData() ? "" : " WHERE " + head + ".bill_status = ?") + (columns.isEmpty() ? " LIMIT 1" : "");
    }

    private static void compareBatch(NamedParameterJdbcTemplate jdbc, Revision before, Revision after, String objectKey, List<BillPublicationGuard> guards, List<Draft> batch) {
        Map<Long, Set<String>> frozen = new HashMap<>();
        if (!guards.isEmpty()) {
            var ids = batch.stream().map(Draft::id).collect(Collectors.toSet());
            for (var guard : guards) {
                guard.frozenFields(objectKey, ids).forEach((id, fields) -> frozen.computeIfAbsent(id, ignored -> new HashSet<>()).addAll(fields));
            }
        }
        Map<ReferenceScope, BillReferences.Selections> references = new HashMap<>();
        for (var draft : batch) {
            compare(before, after, draft.values(), draft.orgId(), frozen.getOrDefault(draft.id(), Set.of()), references);
        }
        references.forEach((scope, selections) -> selections.validate(jdbc, scope.orgId(), () -> after.conflict(scope.fieldName())));
    }

    private static void compare(Revision before, Revision after, Map<String, Object> values, long orgId, Set<String> frozen, Map<ReferenceScope, BillReferences.Selections> references) {
        var locked = after.locked(values, frozen);
        if (locked.isEmpty()) {
            return;
        }
        var previouslyLocked = before.locked(values, frozen);
        for (Field field : after.fields().values()) {
            Field previous = before.fields().get(field.id());
            if (after.blocks(field, values, locked) && (previous == null || !before.blocks(previous, values, previouslyLocked))) {
                throw after.conflict(field.name());
            }
            if (!locked.contains(field.id())) {
                continue;
            }
            Field original = previouslyLocked.contains(field.id()) ? previous : null;
            if (frozen.contains(field.id()) && after.calculated(field) && !before.calculated(original)) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "暂存单据中“" + field.name() + "”已由下推保护，不能改为计算、合计或反写累计字段");
            }
            if (BillReferenceSource.target(field) == null || BillValues.empty(values.get(field.key()))) {
                continue;
            }
            var selection = field.rules() == null ? null : field.rules().selection();
            if (selection != null && (original == null || original.rules() == null || !selection.equals(original.rules().selection())
                    || BillSelectionPlan.sources(selection).stream().anyMatch(id -> locked.contains(id) && !previouslyLocked.contains(id)))) {
                throw after.conflict(field.name());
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
        var selection = field.rules() == null ? null : field.rules().selection();
        if (selection != null && !Objects.equals(original.objectRef().nameFieldId(), field.objectRef().nameFieldId())) {
            return false;
        }
        var filter = field.rules() == null ? null : field.rules().filter();
        if (filter == null) {
            return true;
        }
        if (original.rules() == null || !filter.equals(original.rules().filter()) || filter.fieldId() != null && locked.contains(filter.fieldId()) && !previouslyLocked.contains(filter.fieldId())) {
            return false;
        }
        // “名称”可指向单号或一个单头文本字段，修改它会改变相同过滤表达式的实际含义。
        return !"name".equals(filter.attribute()) || Objects.equals(original.objectRef().nameFieldId(), field.objectRef().nameFieldId());
    }

    /** 过滤来源仍可编辑时，用户可以通过修改来源解除限制，预检仅核对引用本身的有效性。 */
    private static Filter fixedFilter(Field field, Set<String> locked) {
        Filter filter = field.rules() == null ? null : field.rules().filter();
        return filter != null && filter.fieldId() != null && !locked.contains(filter.fieldId()) ? null : filter;
    }
}
