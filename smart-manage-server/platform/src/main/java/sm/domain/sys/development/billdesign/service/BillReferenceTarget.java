package sm.domain.sys.development.billdesign.service;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

/** 目标字段的授权视图。投用检查可以用待检查的任职解析同一规则，但不取得实际操作授权。 */
record BillReferenceTarget(BillDefinitionForm model, long orgId, long userId, BillFieldAccess fields) {
    BillReferenceTarget(BillRuntimeReader.Access access) {
        this(access.model(), access.orgId(), access.userId(), access.fields());
    }

    boolean displayReadable(BillObjectRef ref) {
        return (ref.nameFieldId() == null || fields.readable(ref.nameFieldId())) && nameReadable();
    }

    boolean nameReadable() {
        return !model.hasMasterData() || model.entities().getFirst().fields().stream()
                .filter(field -> "name".equals(field.key())).allMatch(field -> fields.readable(field.id()));
    }

    boolean propertyReadable(String property) {
        return !property.startsWith("field:") || fields.readable(property.substring("field:".length()));
    }
}
