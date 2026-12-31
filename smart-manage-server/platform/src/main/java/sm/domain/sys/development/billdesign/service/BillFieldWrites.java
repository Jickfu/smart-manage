package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 拒绝客户端对受限字段的任何显式输入，包括清空。原值只从持锁单据取回，绝不接受前端回传作为依据。 */
final class BillFieldWrites {
    private BillFieldWrites() {
    }

    static Map<String, Object> readable(Access access, String key, Map<String, Object> values) {
        if (access.fields().hidden().isEmpty()) {
            return values;
        }
        var result = new LinkedHashMap<>(values);
        var entity = access.model().entities().stream().filter(item -> key.equals(item.key())).findFirst().orElseThrow();
        entity.fields().stream().filter(field -> !access.fields().readable(field.id())).forEach(field -> result.remove(field.key()));
        return result;
    }

    static void requireWritable(BillFieldAccess fields, Section entity, Map<String, Object> values) {
        check(values != null, "缺少字段集合");
        for (var field : entity.fields()) {
            if (values.containsKey(field.key())) {
                fields.requireWrite(field.id());
            }
        }
    }

    static BillSaveForm restore(Access access, BillSaveForm input, BillRecordVO previous) {
        var fields = access.fields();
        if (fields.hidden().isEmpty() && fields.readOnly().isEmpty()) {
            return input;
        }
        var entities = access.model().entities();
        var values = restore(fields, entities.getFirst(), input.values(), previous == null ? null : previous.values());
        check(input.entries() != null, "缺少分录集合");
        var entries = new LinkedHashMap<>(input.entries());
        for (var entity : entities.subList(1, entities.size())) {
            if (entity.fields().stream().allMatch(field -> fields.writable(field.id()))) {
                continue;
            }
            var rows = input.entries().get(entity.key());
            check(rows != null && rows.size() <= 100, "请核对分录及行数");
            var existing = previous == null ? new LinkedHashMap<Long, Map<String, Object>>() : previous.entries().get(entity.key()).stream().collect(Collectors.toMap(BillRecordVO.Row::id, BillRecordVO.Row::values));
            var prepared = new ArrayList<BillSaveForm.Row>();
            for (var row : rows) {
                check(row != null, "缺少分录行");
                var old = row.id() == null ? null : existing.remove(row.id());
                check(row.id() == null || old != null, "明细行重复或不属于当前单据");
                prepared.add(row.withValues(restore(fields, entity, row.values(), old)));
            }
            check(existing.isEmpty(), "当前无权删除包含受限字段的分录行");
            entries.put(entity.key(), prepared);
        }
        return input.withData(values, entries);
    }

    /** 条件来源不可读时，页面无法预判显隐。首轮计算已恢复实际隐藏的值，此时不能将用户的改动静默丢弃。 */
    static void verifyVisibility(Access access, BillSaveForm input, BillSaveForm prepared) {
        if (access.fields().hidden().isEmpty()) {
            return;
        }
        for (var entity : access.model().entities()) {
            for (var field : entity.fields()) {
                var rules = field.rules();
                if (rules == null || rules.visibleWhen() == null || access.fields().readable(rules.visibleWhen().fieldId())
                        || !access.fields().writable(field.id()) || rules.sumFieldId() != null || BillRulePlan.calculated(access.model(), field.id())) {
                    continue;
                }
                if ("head".equals(entity.key())) {
                    verifyVisible(entity, field, input.values(), prepared.values());
                } else {
                    // 输入阶段保持请求行序，原值已经按持锁行 ID 匹配，不按数据库顺序比较。
                    var source = input.entries().get(entity.key());
                    var result = prepared.entries().get(entity.key());
                    for (int index = 0; index < source.size(); index++) {
                        verifyVisible(entity, field, source.get(index).values(), result.get(index).values());
                    }
                }
            }
        }
    }

    private static void verifyVisible(Section entity, Field field, Map<String, Object> input, Map<String, Object> prepared) {
        if (!input.containsKey(field.key()) || BillRowRules.matches(entity, prepared, field.rules().visibleWhen())) {
            return;
        }
        var supplied = input.get(field.key());
        var retained = prepared.get(field.key());
        check(BillValues.empty(supplied) && BillValues.empty(retained) || BillRowRules.equal(field, supplied, retained), field.name() + "当前不可修改");
    }

    private static Map<String, Object> restore(BillFieldAccess fields, Section entity, Map<String, Object> input, Map<String, Object> old) {
        requireWritable(fields, entity, input);
        var result = new LinkedHashMap<>(input);
        for (var field : entity.fields()) {
            if (!fields.writable(field.id())) {
                var rules = field.rules();
                if (old != null) {
                    result.put(field.key(), old.get(field.key()));
                } else if (rules == null || rules.defaultSource() == null && rules.defaultValue() == null) {
                    result.put(field.key(), null);
                }
            }
        }
        return result;
    }
}
