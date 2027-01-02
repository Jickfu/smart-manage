package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

/** 把已发布模型投影为外部业务契约，设计布局、物理绑定和插件实现不离开设计器。 */
final class BillDescriptors {
    static final List<BillDescriptor.Operation> OPERATIONS = List.of(BillDescriptor.Operation.QUERY, BillDescriptor.Operation.READ,
            BillDescriptor.Operation.CREATE_DRAFT, BillDescriptor.Operation.REFERENCE, BillDescriptor.Operation.PREPARE_DRAFT);

    static List<BillDescriptor.Operation> operations(boolean workflowEnabled) {
        return workflowEnabled ? java.util.stream.Stream.concat(OPERATIONS.stream(), java.util.stream.Stream.of(BillDescriptor.Operation.WORKFLOW)).toList() : OPERATIONS;
    }

    // 资料只开放受控引用。单据网关的读写、草稿与流程命令有独立的授权和状态语义。
    static final List<BillDescriptor.Operation> MASTER_OPERATIONS = List.of(BillDescriptor.Operation.REFERENCE);

    private BillDescriptors() {
    }

    static BillDescriptor published(BillDefinitionForm model, int version) {
        var sections = model.entities();
        if (model.hasMasterData()) {
            var published = sections.getFirst().fields().stream()
                    .filter(field -> "name".equals(field.key()) || model.masterData().lookupFields().contains(field.id()))
                    .map(field -> field(field, false, MASTER_OPERATIONS, false))
                    .toList();
            return new BillDescriptor(model.objectKey(), model.name(), version, "METADATA",
                    published, List.of(), MASTER_OPERATIONS, model.masterData());
        }
        var entries = sections.stream().skip(1)
                .map(section -> new BillDescriptor.Entry(section.id(), section.key(), section.name(), fields(model, section, Set.of(), null), section.parentEntryId(), section.parentQuantityFieldId(), section.quantityFieldId())).toList();
        // 发布校验要求保留保存操作。提交、删除仍是页面命令，不自动开放为跨单据操作。
        return new BillDescriptor(model.objectKey(), model.name(), version, "METADATA",
                fields(model, sections.getFirst(), BillAccumulators.eligible(model), BillDataPolicies.owner(model)), entries, operations(model.workflowEnabled()));
    }

    /** 资料维护者有独立导入导出权限，不能复用只含公开选择列的资料引用视图。 */
    static BillDescriptor exchange(BillDefinitionForm model, int version) {
        if (!model.hasMasterData()) {
            return published(model, version);
        }
        return new BillDescriptor(model.objectKey(), model.name(), version, "METADATA",
                fields(model, model.entities().getFirst(), Set.of(), null), List.of(), MASTER_OPERATIONS, model.masterData());
    }

    private static List<BillDescriptor.Field> fields(BillDefinitionForm model, BillDefinitionForm.Section section, Set<String> accumulators, BillDefinitionForm.Field owner) {
        return section.fields().stream().map(field -> field(field, accumulators.contains(field.id()), OPERATIONS, field.equals(owner) || BillRulePlan.calculated(model, field.id()))).toList();
    }

    static List<BillDescriptor.Choice> options(BillDefinitionForm.Field field) {
        return field.options() == null
                ? List.<BillDescriptor.Choice>of()
                : field.options().stream()
                        .map(choice -> new BillDescriptor.Choice(choice.value(), choice.label(), Boolean.TRUE.equals(choice.disabled()))).toList();
    }

    private static BillDescriptor.Field field(BillDefinitionForm.Field field, boolean accumulator, List<BillDescriptor.Operation> operations, boolean managed) {
        var rules = field.rules();
        // 创建可写只描述跨对象创建草稿的入参。资料维护页仍按自身的保存授权和字段规则编辑。
        boolean writable = !managed && operations.contains(BillDescriptor.Operation.CREATE_DRAFT)
                && BillFieldChecks.acceptsDraftValue(field);
        String target = BillReferenceSource.target(field);
        boolean decimal = "DECIMAL".equals(field.type());
        // 从其他来源切回固定值会保留 FIXED。只有确实配置了非空值才能免除必填映射，false 和零都有效。
        boolean defaulted = managed || rules != null && (!BillValues.empty(rules.defaultValue())
                || rules.defaultSource() != null && !"FIXED".equals(rules.defaultSource()));
        return new BillDescriptor.Field(field.id(), field.key(), field.name(), field.type(),
                "BASIC".equals(target) ? field.category() : null, target, options(field), writable, BillFieldChecks.needsValue(field, false),
                "TEXT".equals(field.type()) ? Objects.requireNonNullElse(field.maxLength(), 255) : null,
                decimal ? Objects.requireNonNullElse(field.precision(), 16) : null,
                decimal ? Objects.requireNonNullElse(field.scale(), 2) : null, field.objectRef(),
                defaulted,
                rules == null || rules.filter() == null ? null : rules.filter().fieldId(), accumulator);
    }
}
