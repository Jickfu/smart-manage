package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 发布与运行共用的引用投影边界。属性不能通过伪造类型、路径或别名扩大读取范围。 */
final class BillObjectRefChecks {
    private static final Set<String> SCALARS = Set.of("TEXT", "INTEGER", "DECIMAL", "BOOLEAN", "DATE", "DATETIME", "ENUM");
    private static final Map<String, String> HEADER = Map.of("bizDate", "DATE", "billStatus", "TEXT");

    private BillObjectRefChecks() {
    }

    static String objectKey(Field field) {
        return field.objectRef() == null ? null : field.objectRef().objectKey();
    }

    static void shape(Field field) {
        var ref = field.objectRef();
        check("BILL".equals(field.target()) == (ref != null), field.name() + "需正确指定业务对象");
        if (ref == null) {
            return;
        }
        check(field.category() == null && text(ref.objectKey(), 120) && ref.version() > 0, field.name() + "的业务对象或版本无效");
        check(ref.nameFieldId() == null || text(ref.nameFieldId(), 80), field.name() + "的名称字段无效");
        var ids = new HashSet<String>();
        check(ref.properties().size() <= 20, field.name() + "最多选择20项引用属性");
        for (var property : ref.properties()) {
            check(text(property.id(), 86) && ids.add(property.id()) && text(property.name(), 100)
                    && property.type() != null && SCALARS.contains(property.type()), field.name() + "的引用属性无效或重复");
        }
    }

    static void validate(BillObjectRef ref, BillDescriptor target) {
        check(target.operations().contains(BillDescriptor.Operation.REFERENCE) && target.objectKey().equals(ref.objectKey()), "所选单据未公开引用能力");
        // 已发布的设计字段不能换键、换类型或移除。目标只改布局时仍以当前授权读取，代码提供方按精确版本接入。
        BillChecks.current(BillObjectRef.acceptsVersion("CODE".equals(target.definitionSource()), target.version(), ref.version()));
        var spec = target.masterData();
        check(!Boolean.TRUE.equals(ref.leafOnly()) || spec != null && spec.tree(), "仅树形资料支持只选末级");
        var fields = target.fields().stream().filter(field -> field.target() == null && SCALARS.contains(field.type()))
                .collect(Collectors.toMap(BillDescriptor.Field::id, Function.identity()));
        if (ref.nameFieldId() != null) {
            var name = fields.get(ref.nameFieldId());
            check(name != null && "TEXT".equals(name.type()) && (spec == null || "name".equals(name.key())), "引用名称应选择单据头的文本字段");
        }
        for (var property : ref.properties()) {
            String id = property.id();
            String type = spec == null ? HEADER.get(id) : null;
            if (id.startsWith("field:")) {
                var source = fields.get(id.substring("field:".length()));
                type = source == null ? null : source.type();
            }
            check(type != null && type.equals(property.type()), "引用属性不存在或类型不匹配：" + property.name());
        }
    }

    static String propertyType(Field source, String property) {
        if (property == null || BillReferenceSource.target(source) == null) {
            return null;
        }
        if (Set.of("id", "name", "number").contains(property)) {
            return "TEXT";
        }
        if (source.objectRef() == null) {
            return null;
        }
        return source.objectRef().properties().stream().filter(item -> property.equals(item.id()))
                .map(BillObjectRef.Property::type).findFirst().orElse(null);
    }

    static boolean defaultValue(BillDefinitionForm model, Section entity, Field field) {
        var rules = field.rules();
        var source = BillSelectionPlan.source(model, entity, rules.defaultFieldId());
        String type = propertyType(source, rules.referenceProperty());
        if (type == null || BillFieldChecks.multiple(source) || Boolean.TRUE.equals(rules.hidden()) ||
                Boolean.TRUE.equals(rules.readOnly()) || rules.readOnlyWhen() != null) {
            return false;
        }
        var filter = source.rules() == null ? null : source.rules().filter();
        check(filter == null || !field.id().equals(filter.fieldId()), field.name() + "不能同时作为引用的过滤条件和取值目标");
        return "TEXT".equals(field.type()) || Set.of("DATE", "DECIMAL", "INTEGER", "DATETIME", "ENUM", "BOOLEAN").contains(field.type()) && type.equals(field.type());
    }

    private static boolean text(String value, int maxLength) {
        return value != null && !value.isBlank() && !value.contains("\0") && value.length() <= maxLength;
    }
}
