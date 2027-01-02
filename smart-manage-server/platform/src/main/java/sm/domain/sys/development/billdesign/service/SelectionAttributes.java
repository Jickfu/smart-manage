package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 仅在一次选择或一轮写入校验内按来源字段复用授权属性。只在命中的条件分支实际读取。 */
final class SelectionAttributes {
    private final BillObjectReferences objects;
    private final long orgId;
    private final boolean writing;
    private final Map<String, Map<Long, BillReferencePage.Item>> cache = new HashMap<>();

    SelectionAttributes(BillObjectReferences objects, long orgId, boolean writing) {
        this.objects = objects;
        this.orgId = orgId;
        this.writing = writing;
    }

    String read(Field field, Object value, String property) {
        return read(field, value, property, () -> List.of(Long.valueOf(value.toString())));
    }

    String read(Field field, Object value, String property, Supplier<List<Long>> ids) {
        if (BillValues.empty(value)) {
            return null;
        }
        var records = cache.computeIfAbsent(field.id(), key -> objects.selectionProperties(BillReferenceSource.of(field), orgId, ids.get(), writing));
        var record = records.get(Long.valueOf(value.toString()));
        check(record != null && (!property.startsWith("field:") || record.properties().containsKey(property)), field.name() + "引用已失效或无权读取过滤属性");
        return record.value(property);
    }
}
