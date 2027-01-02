package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Step;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.system.bill.StandardBillStatus;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;
import static sm.domain.sys.development.billdesign.service.BillTableFields.column;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 只收集本次明确选择的空值。校验按整张暂存单执行，实际更新只写目标列，不走业务保存和事件。 */
@Component
@RequiredArgsConstructor
class BillBackfill {
    private static final int MAX_CELLS = 500;
    // 一张单据可能含多个满行分录。分批加载整单，避免把 500 张单及全部分录同时留在内存中。
    private static final int DRAFT_BATCH_SIZE = 25;
    private static final long CHECK_BUDGET_NANOS = 15_000_000_000L;
    // 数据库的空白字符分类受排序区域影响。用与 String.isBlank 相同的字符集合生成固定 SQL 字面量。
    private static final String WHITESPACE = IntStream.rangeClosed(1, Character.MAX_VALUE).filter(Character::isWhitespace)
            .mapToObj(code -> "\\%04x".formatted(code)).collect(Collectors.joining("", "U&'", "'"));
    private final JdbcTemplate jdbc;
    private final CurrentUserContext user;
    private final BillTableStore tables;
    private final BillFillRules rules;
    private final FormulaCatalog functions;
    private final BillReferences references;
    private final List<BillPublicationGuard> guards;

    record Write(Section section, Field field, long rowId, Object value) {
    }

    record Draft(long id, int version, String input, List<Write> writes) {
        // 整体定义已经独立核对，避免为每个空值重复序列化整份实体和字段配置。
        String evidence() {
            var values = writes.stream().map(write -> List.of(write.section().id(), write.field().id(), write.rowId(), write.value())).toList();
            return BillEvidence.hash(id, version, input, values);
        }
    }

    record Plan(List<Step> steps, List<String> issues, List<Draft> drafts) {
    }

    private record Target(Section section, Field field, Function<Map<String, Object>, Object> compute, int affected, List<String> samples) {
        Step step(int passed) {
            String label = section.name() + " / " + field.name() + "，待补齐 " + affected + " 项，通过 " + passed + " 项";
            return new Step(section.id(), field.id(), field.name(), field.key(), section.tableName(), field.column(), "BACKFILL", null, null, label, affected, passed, List.copyOf(samples));
        }
    }

    Plan inspect(BillDefinitionForm installed, BillDefinitionForm next, List<Step> structure, List<Fill> fills) {
        var selected = fills.stream().collect(Collectors.toMap(Fill::fieldId, Function.identity()));
        var ids = structure.stream().filter(step -> "REQUIRED".equals(step.kind()) || "ADD_COLUMN".equals(step.kind()) && selected.containsKey(step.fieldId()))
                .map(Step::fieldId).collect(Collectors.toCollection(LinkedHashSet::new));
        check(ids.containsAll(selected.keySet()), "只允许为新增列或本次收紧必填的字段指定回填规则");
        if (ids.isEmpty()) {
            return new Plan(List.of(), List.of(), List.of());
        }
        if (!fills.isEmpty()) {
            StpUtil.checkPermission(BillDesignPermission.BACKFILL);
        }
        long start = System.nanoTime();
        var issues = new LinkedHashSet<String>();
        var targets = new LinkedHashMap<String, Target>();
        var affected = new TreeSet<Long>();
        long total = 0;
        for (var entity : next.entities()) {
            for (var field : entity.fields()) {
                if (!ids.contains(field.id())) {
                    continue;
                }
                checkBudget(start);
                var scope = scope(installed, entity.id(), field.id());
                int count = scope.count(jdbc);
                String label = entity.name() + " / " + field.name() + "：";
                Function<Map<String, Object>, Object> compute = null;
                var fill = selected.get(field.id());
                if (fill != null) {
                    try {
                        compute = rules.bind(installed, next, scope.section(), field, fill, ids, user.getOrgId());
                    } catch (BizException invalid) {
                        issues.add(label + invalid.getMsg());
                    }
                }
                if (count > 0) {
                    if (fill == null) {
                        issues.add(label + (BillFieldChecks.multiple(field) ? "多选字段须先补录或改用提交必填" : "存在存量空值，请配置回填、先补录或改用提交必填"));
                    }
                    if (next.hasMasterData()) {
                        issues.add(label + "基础资料须在资料维护中补齐，不允许批量改写");
                    }
                    total += count;
                    if (total <= MAX_CELLS && !next.hasMasterData()) {
                        affected.addAll(scope.owners(jdbc, count));
                    }
                }
                targets.put(field.id(), new Target(entity, field, compute, count, new ArrayList<>()));
            }
        }
        var drafts = new ArrayList<Draft>();
        var passed = new HashMap<String, Integer>();
        if (total > MAX_CELLS) {
            issues.add("一次最多处理 " + MAX_CELLS + " 个空值，请分步补录或安排维护窗口");
        } else if (!affected.isEmpty()) {
            if (!fills.isEmpty()) {
                // 明细回填同样会更新单头版本。自定义触发器或重写规则可能改写其他业务数据，不能随普通发布运行。
                var sections = targets.values().stream().filter(item -> item.affected() > 0).map(item -> item.section().id()).collect(Collectors.toSet());
                for (var section : installed.entities()) {
                    if (BillTableSchema.isHead(section) || sections.contains(section.id())) {
                        checkUpdates(table(installed, section));
                    }
                }
            }
            boolean sample = StpUtil.hasPermission(BillDesignPermission.SAMPLES);
            var protectedFields = new HashMap<Long, Set<String>>();
            for (var provider : guards) {
                provider.backfillProtectedFields(installed.objectKey(), affected).forEach((id, fields) -> protectedFields.computeIfAbsent(id, ignored -> new HashSet<>()).addAll(fields));
            }
            var evaluator = new BillRulePlan(next, functions);
            var idsToCheck = List.copyOf(affected);
            for (int offset = 0; offset < idsToCheck.size(); offset += DRAFT_BATCH_SIZE) {
                checkBudget(start);
                var batch = idsToCheck.subList(offset, Math.min(offset + DRAFT_BATCH_SIZE, idsToCheck.size()));
                var records = tables.backfillBatch(installed, user.getOrgId(), user.getUserId(), batch);
                if (records.size() != batch.size()) {
                    issues.add("存在当前组织或可编辑范围之外的记录，不能部分执行");
                }
                for (var record : records) {
                    checkBudget(start);
                    try {
                        var draft = inspectDraft(record, next, targets, evaluator, protectedFields.getOrDefault(record.id(), Set.of()), sample);
                        drafts.add(draft);
                        for (var write : draft.writes()) {
                            passed.merge(write.field().id(), 1, Integer::sum);
                        }
                    } catch (BizException invalid) {
                        // 行级异常不回传实际值、组织、ID 或业务规则内部异常。
                        issues.add("存量记录未通过类型、引用或业务规则校验，请检查回填来源和编辑条件");
                    } catch (Blocked blocked) {
                        issues.add(blocked.getMessage());
                    }
                }
            }
        }
        checkBudget(start);
        var steps = targets.values().stream().filter(target -> target.affected() > 0 || target.compute() != null)
                .map(target -> target.step(passed.getOrDefault(target.field().id(), 0))).toList();
        if (issues.isEmpty()) {
            check(steps.stream().allMatch(step -> step.affected() == step.passed()), "回填范围已变化，请重新预检");
        }
        return new Plan(steps, List.copyOf(issues), List.copyOf(drafts));
    }

    private static void checkBudget(long start) {
        check(System.nanoTime() - start < CHECK_BUDGET_NANOS, "回填检查超时，请分步处理或安排维护窗口");
    }

    private void checkUpdates(String name) {
        var customized = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM pg_catalog.pg_trigger WHERE tgrelid=pg_catalog.to_regclass(?) AND NOT tgisinternal)
                    OR EXISTS(SELECT 1 FROM pg_catalog.pg_rewrite WHERE ev_class=pg_catalog.to_regclass(?))
                """, Boolean.class, name, name);
        check(!Boolean.TRUE.equals(customized), "表存在自定义触发器或写入规则，请先核对后再回填：" + name);
    }

    /** 独立于业务异常的可公开原因，避免按提示文案反推权限与状态。 */
    private static final class Blocked extends RuntimeException {
        Blocked(String message) {
            super(message);
        }
    }

    /** 在旧表和旧列上统计全量约束范围，新增字段尚无物理列，已有行全部待处理。 */
    static Scope scope(BillDefinitionForm installed, String sectionId, String fieldId) {
        var old = installed.entities().stream().filter(item -> item.id().equals(sectionId)).findFirst().orElseThrow();
        var original = old.fields().stream().filter(item -> item.id().equals(fieldId)).findFirst().orElse(null);
        String source = table(installed, old);
        String where = original == null ? "" : " WHERE " + empty(original);
        return new Scope(old, source + where);
    }

    record Scope(Section section, String source) {
        int count(JdbcTemplate jdbc) {
            return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM " + source, Integer.class));
        }

        List<Long> owners(JdbcTemplate jdbc, int count) {
            String owner = BillTableSchema.isHead(section) ? "id" : "parent_id";
            var records = jdbc.queryForList("SELECT " + owner + " FROM " + source + " ORDER BY id LIMIT " + (MAX_CELLS + 1), Long.class);
            check(records.size() == count, "存量数据发生变化，请重新预检");
            return records;
        }
    }

    private static String empty(Field field) {
        String key = column(field);
        return switch (field.type()) {
            case "TEXT" -> "(" + key + " IS NULL OR pg_catalog.btrim(" + key + ", " + WHITESPACE + ")='')";
            case "MULTI_ENUM" -> "coalesce(cardinality(" + key + "),0)=0";
            default -> key + " IS NULL";
        };
    }

    private Draft inspectDraft(BillRecordVO before, BillDefinitionForm next, Map<String, Target> targets, BillRulePlan plan, Set<String> frozen, boolean sample) {
        long org = user.getOrgId();
        long actor = user.getUserId();
        long id = before.id();
        if (!StandardBillStatus.SAVED.getValue().equals(before.billStatus())) {
            throw new Blocked("存在已提交或已审核的历史单据，不能自动回填，请先调整必填策略");
        }
        var writes = new ArrayList<Write>();
        var head = project(next.entities().getFirst(), before.values(), id, targets, writes, frozen, sample ? before.number() : null);
        var entries = new LinkedHashMap<String, List<BillSaveForm.Row>>();
        for (var section : next.entities().subList(1, next.entities().size())) {
            var rows = new ArrayList<BillSaveForm.Row>();
            for (var original : before.entries().getOrDefault(section.key(), List.of())) {
                rows.add(new BillSaveForm.Row(original.id(), project(section, original.values(), original.id(), targets, writes, frozen, sample ? before.number() : null), null, null, original.parentRowId(), null));
            }
            entries.put(section.key(), rows);
        }
        // 明确提供每个新字段的空值，不能在迁移时自动应用设计默认值或顺带修改派生列。
        var input = new BillSaveForm(next.objectKey(), null, org, id, before.version(), before.bizDate(), head, entries);
        var existing = new LinkedHashMap<>(before.entries());
        entries.keySet().forEach(key -> existing.putIfAbsent(key, List.of()));
        var previous = new BillRecordVO(id, before.version(), before.number(), before.bizDate(), before.billStatus(), before.values(), existing);
        var command = BillValues.prepare(next, input, false, actor, previous, references);
        var context = BillValues.context(next, command, false, actor);
        plan.calculate(next, command, references, previous, context, BillRulePlan.Phase.FORM_INPUT);
        plan.verify(command, previous, context, List.copyOf(frozen));
        BillValues.verify(next, command, false);
        references.validate(next, command, org, previous);
        sameValues(next.entities().getFirst(), head, command.values());
        for (var section : next.entities().subList(1, next.entities().size())) {
            var oldRows = entries.get(section.key());
            var currentRows = command.entries().get(section.key());
            check(oldRows.size() == currentRows.size(), "回填不能改变明细数量");
            for (int index = 0; index < oldRows.size(); index++) {
                sameValues(section, oldRows.get(index).values(), currentRows.get(index).values());
            }
        }
        return new Draft(id, before.version(), BillEvidence.hash(before), List.copyOf(writes));
    }

    private static void sameValues(Section section, Map<String, Object> input, Map<String, Object> calculated) {
        for (var field : section.fields()) {
            check(BillRowRules.equal(field, input.get(field.key()), calculated.get(field.key())), "回填不能改变其他业务值");
        }
    }

    private static Map<String, Object> project(Section section, Map<String, Object> original, long row, Map<String, Target> targets, List<Write> writes, Set<String> frozen, String sample) {
        var values = new LinkedHashMap<String, Object>();
        for (var field : section.fields()) {
            Object value = original.get(field.key());
            var target = targets.get(field.id());
            if (target != null && BillValues.empty(value)) {
                if (sample != null && target.samples().size() < 3 && !target.samples().contains(sample)) {
                    target.samples().add(sample);
                }
                if (frozen.contains(field.id())) {
                    throw new Blocked("存在下推保护字段或有效反写金额，不能自动回填");
                }
                check(target.compute() != null, "没有有效回填规则");
                value = target.compute().apply(original);
                check(!BillValues.empty(value) && BillValues.valid(field, value), "回填结果与目标不符");
                writes.add(new Write(section, field, row, value));
            }
            values.put(field.key(), value == null && BillFieldChecks.multiple(field) ? List.of() : value);
        }
        return values;
    }

    void execute(BillDefinitionForm model, Plan plan) {
        if (plan.drafts().isEmpty()) {
            return;
        }
        long actor = user.getUserId();
        var updates = new LinkedHashMap<String, List<Object[]>>();
        var versions = new ArrayList<Object[]>();
        for (var draft : plan.drafts()) {
            for (var write : draft.writes()) {
                var field = write.field();
                String sql = "UPDATE " + table(model, write.section()) + " SET " + column(field) + "=?,update_time=now(),update_user=? WHERE id=? AND " + empty(field);
                updates.computeIfAbsent(sql, ignored -> new ArrayList<>()).add(new Object[]{BillTableFields.parameter(field, write.value()), actor, write.rowId()});
            }
            versions.add(new Object[]{actor, draft.id(), draft.version(), StandardBillStatus.SAVED.getValue()});
        }
        // 先按目标列批量补齐，整单版本最后只推进一次。任何一行未命中均使发布事务回滚。
        updates.forEach(this::updateBatch);
        String head = table(model, model.entities().getFirst());
        updateBatch("UPDATE " + head + " SET version=version+1,update_time=now(),update_user=? WHERE id=? AND version=? AND bill_status=?", versions);
    }

    private void updateBatch(String sql, List<Object[]> arguments) {
        var counts = jdbc.batchUpdate(sql, arguments);
        current(counts.length == arguments.size());
        for (int count : counts) {
            current(count == 1);
        }
    }
}
