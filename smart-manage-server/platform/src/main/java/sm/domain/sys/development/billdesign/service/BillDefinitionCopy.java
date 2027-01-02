package sm.domain.sys.development.billdesign.service;

import java.util.Map;
import java.util.function.UnaryOperator;

import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 复制单据及应用时保留定义内部的稳定标识，只处理有明确类型的资源引用。 */
final class BillDefinitionCopy {
    private BillDefinitionCopy() {
    }

    static BillDefinitionForm remap(BillDefinitionForm source, String objectKey, String name, Map<String, String> tablesBySectionId, Map<String, String> referencesByKey) {
        check(!source.objectKey().equals(objectKey), "复制对象须使用独立的业务键");
        check(tablesBySectionId != null && source.entities().size() == tablesBySectionId.size()
                && source.entities().stream().allMatch(section -> tablesBySectionId.get(section.id()) != null), "请为每个实体指定独立的物理表");
        var model = rewrite(source, objectKey, name, tablesBySectionId, ref -> {
            String key = referencesByKey.getOrDefault(ref.objectKey(), ref.objectKey());
            return ref.objectKey().equals(key) ? ref : new BillObjectRef(key, ref.version(), ref.nameFieldId(), ref.properties(), ref.leafOnly());
        });
        BillChecks.publish(model);
        return model;
    }

    static BillDefinitionForm rewrite(BillDefinitionForm source, String key, String name, Map<String, String> tables, UnaryOperator<BillObjectRef> rebind) {
        var sections = source.entities().stream().map(section -> new Section(section.id(), section.key(), section.name(),
                tables.getOrDefault(section.id(), section.tableName()), section.fields().stream().map(field -> rebind(field, rebind)).toList(), section.parentEntryId(), section.parentQuantityFieldId(), section.quantityFieldId())).toList();
        return new BillDefinitionForm(key, name, sections, source.layout(), source.listFields(), source.operations(), source.plugins(), source.listView(),
                source.workflowEnabled(), source.masterData(), source.numbering(), source.attachments(), source.dataPolicy(), source.sourceLockedFields(), source.rules(), source.commands());
    }

    private static Field rebind(Field field, UnaryOperator<BillObjectRef> rebind) {
        if (field.objectRef() == null) {
            return field;
        }
        var bound = rebind.apply(field.objectRef());
        return new Field(field.id(), field.key(), field.name(), field.type(), field.column(), field.required(), field.maxLength(), field.precision(),
                field.scale(), field.category(), field.options(), field.target(), field.rules(), bound);
    }
}
