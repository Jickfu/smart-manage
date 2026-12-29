package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Objects;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

/** 把已发布模型投影为外部业务契约，设计布局、物理绑定和插件实现不离开设计器。 */
final class BillDescriptors {
    private BillDescriptors() {
    }

    static BillDescriptor published(BillDefinitionForm model, int version) {
        var sections = model.entities();
        var entries = sections.stream().skip(1)
                .map(section -> new BillDescriptor.Entry(section.id(), section.key(), section.name(), fields(section))).toList();
        // 发布校验要求保留保存操作。提交、删除仍是页面命令，不自动开放为跨单据操作。
        return new BillDescriptor(model.objectKey(), model.name(), version, "METADATA",
                fields(sections.getFirst()), entries, List.of(BillDescriptor.Operation.values()));
    }

    private static List<BillDescriptor.Field> fields(BillDefinitionForm.Section section) {
        return section.fields().stream().map(BillDescriptors::field).toList();
    }

    private static BillDescriptor.Field field(BillDefinitionForm.Field field) {
        var rules = field.rules();
        boolean writable = rules == null || rules.sumFieldId() == null && !Boolean.TRUE.equals(rules.hidden()) && !Boolean.TRUE.equals(rules.readOnly());
        var options = field.options() == null
                ? List.<BillDescriptor.Choice>of()
                : field.options().stream()
                        .map(choice -> new BillDescriptor.Choice(choice.value(), choice.label(), Boolean.TRUE.equals(choice.disabled()))).toList();
        String target = BillReferenceSource.target(field);
        boolean decimal = "DECIMAL".equals(field.type());
        return new BillDescriptor.Field(field.id(), field.key(), field.name(), field.type(),
                "BASIC".equals(target) ? field.category() : null, target, options, writable, BillFieldChecks.needsValue(field, false),
                "TEXT".equals(field.type()) ? Objects.requireNonNullElse(field.maxLength(), 255) : null,
                decimal ? Objects.requireNonNullElse(field.precision(), 16) : null,
                decimal ? Objects.requireNonNullElse(field.scale(), 2) : null, field.objectRef());
    }
}
