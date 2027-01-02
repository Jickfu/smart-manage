package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;

/** 操作和行授权之后按稳定字段身份收窄投影。实体内的业务键可能在不同分录中重复。 */
final class BillFieldSecurity {
    private BillFieldSecurity() {
    }

    /** 逐级传递派生值的读取限制。条件选择分支、合计及引用属性带出也能间接暴露源值。 */
    static BillFieldAccess derive(BillDefinitionForm model, BillFieldAccess access) {
        if (access.hidden().isEmpty()) {
            return access;
        }
        var hidden = new HashSet<>(access.hidden());
        int before;
        do {
            before = hidden.size();
            for (var entity : model.entities()) {
                for (var field : entity.fields()) {
                    var rules = field.rules();
                    if (rules != null && (hidden.contains(rules.sumFieldId()) || hidden.contains(rules.defaultFieldId())
                            || rules.filter() != null && hidden.contains(rules.filter().fieldId()) || BillSelectionPlan.sources(rules.selection()).stream().anyMatch(hidden::contains))) {
                        hidden.add(field.id());
                    }
                }
            }
            if (model.rules() != null) {
                for (var rule : model.rules()) {
                    if (rule.enabled() && "ASSIGN".equals(rule.action()) && !visible(rule, hidden)) {
                        hidden.add(rule.targetId());
                    }
                }
            }
        } while (before != hidden.size());
        return new BillFieldAccess(hidden, access.readOnly());
    }

    static boolean visible(BillRuleForm rule, Set<String> hidden) {
        return !hidden.contains(rule.targetId())
                && rule.conditions().stream().noneMatch(test -> hidden.contains(test.fieldId()) || test.otherId() != null && hidden.contains(test.otherId()))
                && visible(rule.whenTrue(), hidden) && visible(rule.whenFalse(), hidden);
    }

    private static boolean visible(BillRuleForm.Value value, Set<String> hidden) {
        return value == null || (value.fieldId() == null || !hidden.contains(value.fieldId()))
                && (value.arguments() == null || value.arguments().stream().allMatch(argument -> visible(argument, hidden)));
    }

    static BillRecordVO project(Access access, BillRecordVO record) {
        if (access.fields().hidden().isEmpty()) {
            return record;
        }
        var denied = new LinkedHashMap<String, Set<String>>();
        for (var entity : access.model().entities()) {
            denied.put(entity.key(), entity.fields().stream().filter(field -> !access.fields().readable(field.id())).map(BillDefinitionForm.Field::key).collect(Collectors.toSet()));
        }
        return project(record, denied, denied);
    }

    /** 冻结引用只裁剪权限，不重新读取目标业务数据。引用字段可见时仍保留其 ID，只去除未授权的显示文本。 */
    static BillApprovalVO approval(BillApprovalVO snapshot, BillFieldAccess fields, Map<String, BillReferenceTarget> targets) {
        if (fields.hidden().isEmpty() && targets.values().stream().allMatch(target -> target.fields().hidden().isEmpty())) {
            return snapshot;
        }
        var page = BillPageProjection.secure(snapshot.definition(), fields);
        var denied = new LinkedHashMap<String, Set<String>>();
        var labels = new LinkedHashMap<String, Set<String>>();
        for (var entity : page.entities()) {
            var hidden = entity.fields().stream().filter(field -> "HIDDEN".equals(field.access())).map(BillRuntimeVO.Field::key).collect(Collectors.toSet());
            denied.put(entity.key(), hidden);
            var removed = new HashSet<>(hidden);
            for (var field : entity.fields()) {
                var ref = field.objectRef();
                var target = ref == null ? null : targets.get(ref.objectKey());
                if (target != null) {
                    if (!target.displayReadable(ref)) {
                        removed.add(field.key());
                    } else {
                        ref.properties().stream().filter(item -> !target.propertyReadable(item.id())).forEach(item -> removed.add(field.key() + "." + item.id()));
                    }
                }
            }
            labels.put(entity.key(), removed);
        }
        return new BillApprovalVO(snapshot.publishedVersion(), page, project(snapshot.record(), denied, labels));
    }

    private static BillRecordVO project(BillRecordVO record, Map<String, Set<String>> denied, Map<String, Set<String>> labels) {
        var entries = new LinkedHashMap<String, List<BillRecordVO.Row>>();
        record.entries().forEach((key, rows) -> {
            var fields = denied.get(key);
            entries.put(key, rows.stream().map(row -> new BillRecordVO.Row(row.id(), allowed(row.values(), fields), allowed(row.labels(), labels.get(key)), row.parentRowId())).toList());
        });
        return new BillRecordVO(record.id(), record.version(), record.number(), record.bizDate(), record.billStatus(), allowed(record.values(), denied.get("head")), entries,
                allowed(record.labels(), labels.get("head")), record.currentInstanceId(), record.enabled(), record.parentId(), record.attachments(),
                record.retainedAttachmentIds(), record.lockedFields(), record.rowActions());
    }

    private static <Value> Map<String, Value> allowed(Map<String, Value> values, Set<String> denied) {
        if (denied.isEmpty() || values == null) {
            return values;
        }
        var result = new LinkedHashMap<>(values);
        result.keySet().removeIf(name -> {
            int separator = name.indexOf('.');
            if (separator < 0) {
                return denied.contains(name);
            }
            // 多选的整列标题和各成员使用“字段.属性”和“字段.成员ID.属性”两种键。
            String field = name.substring(0, separator);
            return denied.contains(field) || denied.contains(field + name.substring(name.lastIndexOf('.')));
        });
        return result;
    }
}
