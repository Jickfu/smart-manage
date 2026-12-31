package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Condition;
import sm.domain.sys.development.billdesign.model.form.BillListView.Filter;
import sm.domain.sys.development.formula.contract.FormulaCalls;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 方案包内的单据正文与普通设计字段一致。保留稳定身份，只有明确识别的跨库引用才可以重绑。 */
final class BillDeliveryDefinition {
    // 控件最多嵌套十二层，每层含子节点数组。反序列化前即限制深度，未知属性不能在升级时被静默忽略。
    private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32).build()).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    private BillDeliveryDefinition() {
    }

    static BillDefinitionForm read(String definition) {
        check(definition != null && definition.length() <= 1_000_000, "方案对象为空或内容过大");
        try {
            var model = JSON.readValue(definition, BillDefinitionForm.class);
            BillChecks.publish(model);
            portable(model);
            return model;
        } catch (JacksonException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "方案对象格式错误、字段重复或包含未支持的属性");
        }
    }

    static String write(BillDefinitionForm model) {
        return JSON.writeValueAsString(model);
    }

    static Set<String> references(BillDefinitionForm model) {
        var keys = new LinkedHashSet<String>();
        for (var entity : model.entities()) {
            for (var field : entity.fields()) {
                if (field.objectRef() != null) {
                    keys.add(field.objectRef().objectKey());
                }
            }
        }
        return keys;
    }

    static List<String> dependencies(BillDefinitionForm model) {
        var details = new LinkedHashSet<String>();
        if (model.rules() != null) {
            FormulaCalls.keys(JSON.valueToTree(model.rules())).forEach(key -> details.add("函数 " + key));
        }
        for (var entity : model.entities()) {
            for (var field : entity.fields()) {
                if ("BASIC".equals(BillReferenceSource.target(field))) {
                    details.add("通用基础资料分类 " + field.category());
                }
                var ref = field.objectRef();
                if (ref != null) {
                    boolean group = model.hasMasterData() && field.id().equals(model.masterData().groupFieldId());
                    details.add((group ? "分组资料 " : "引用对象 ") + ref.objectKey() + "（版本 " + ref.version() + "）");
                }
            }
        }
        for (var plugin : model.plugins()) {
            details.add("插件 " + plugin.key() + "（" + plugin.event() + "）");
        }
        for (var command : BillActions.custom(model)) {
            details.add("操作处理器 " + command.handler() + "（" + command.name() + "）");
        }
        return List.copyOf(details);
    }

    /** 源库修订号与目标库不可比较。代码对象的版本属于提供方契约，仍由原发布器精确校验。 */
    static BillDefinitionForm bind(BillDefinitionForm model, Map<String, BillDescriptor> targets) {
        if (targets.isEmpty()) {
            return model;
        }
        var sections = new ArrayList<Section>();
        for (var entity : model.entities()) {
            var fields = new ArrayList<Field>();
            for (var field : entity.fields()) {
                var ref = field.objectRef();
                if (ref != null && "METADATA".equals(targets.get(ref.objectKey()).definitionSource())) {
                    int version = targets.get(ref.objectKey()).version();
                    var bound = new BillObjectRef(ref.objectKey(), version, ref.nameFieldId(), ref.properties(), ref.leafOnly());
                    fields.add(new Field(field.id(), field.key(), field.name(), field.type(), field.column(), field.required(), field.maxLength(), field.precision(), field.scale(), field.category(), field.options(), field.target(), field.rules(), bound));
                } else {
                    fields.add(field);
                }
            }
            sections.add(new Section(entity.id(), entity.key(), entity.name(), entity.tableName(), fields));
        }
        return new BillDefinitionForm(model.objectKey(), model.name(), sections, model.layout(), model.listFields(), model.operations(), model.plugins(), model.listView(), model.workflowEnabled(), model.masterData(), model.numbering(), model.attachments(), model.dataPolicy(), model.sourceLockedFields(), model.rules(), model.commands());
    }

    /** 在支持显式环境绑定前，拦住具体记录 ID。对动态当前人、当前组织、编码和枚举值不作数字替换。 */
    static void portable(BillDefinitionForm model) {
        if (model.rules() != null) {
            for (var rule : model.rules()) {
                check(rule.conditions().stream().noneMatch(test -> "id".equals(test.property()) && test.literal() != null),
                        "业务规则“" + rule.name() + "”比较了本地引用 ID，请改用编码或字段比较");
            }
        }
        for (var section : model.entities()) {
            for (var field : section.fields()) {
                var rules = field.rules();
                if (rules == null) {
                    continue;
                }
                String path = section.name() + " / " + field.name();
                if (BillReferenceSource.target(field) != null) {
                    check(BillValues.empty(rules.defaultValue()), path + " 的固定默认值包含本地引用 ID，请改用动态来源或清除后再交付");
                    var filter = rules.filter();
                    check(filter == null || !"id".equals(filter.attribute()) || filter.value() == null, path + " 的引用过滤包含本地 ID，请按编码或同行字段筛选");
                }
                condition(section, path + " / 显示条件", rules.visibleWhen());
                condition(section, path + " / 必填条件", rules.requiredWhen());
                condition(section, path + " / 只读条件", rules.readOnlyWhen());
            }
        }
        for (var command : BillActions.custom(model)) {
            condition(model.entities().getFirst(), command.name() + " / 操作可用条件", command.enabledWhen());
        }
        if (model.listView() != null) {
            var fields = new BillListFields(model);
            filters(fields, "列表固定条件", model.listView().fixedFilters());
            filters(fields, "列表默认条件", model.listView().defaultFilters());
        }
    }

    private static void condition(Section section, String path, Condition condition) {
        if (condition != null && condition.value() != null) {
            var field = BillFieldChecks.find(section, condition.fieldId());
            check(BillReferenceSource.target(field) == null, path + " 使用了“" + field.name() + "”的本地引用 ID，请先调整");
        }
    }

    private static void filters(BillListFields fields, String label, List<Filter> filters) {
        for (var filter : filters) {
            var source = fields.require(filter.path());
            if (source.reference() && !filter.values().isEmpty()) {
                throw new BizException(ResultEnum.PARAM_ERROR, label + " / " + source.field().name() + " 包含本地引用 ID，请先调整");
            }
        }
    }
}
