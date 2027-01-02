package sm.domain.sys.development.billdesign.service;

import java.util.List;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO.Field;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO.Section;

/** 页面只需要可编辑的查询项与联动依赖。固定条件、物理映射及服务插件仅在服务端解释。 */
final class BillPageProjection {
    private BillPageProjection() {
    }

    static BillRuntimeVO.Page page(BillRuntimeReader.Access access, BillActions actions) {
        var model = BillListFields.readable(access.model(), access.fields());
        var excluded = BillActions.custom(model).stream().filter(item -> !actions.allowed(item, access.fields())).map(item -> item.permission()).toList();
        return secure(page(model, access.permissions().stream().filter(item -> !excluded.contains(item)).toList()), access.fields());
    }

    static BillRuntimeVO.Page secure(BillRuntimeVO.Page page, BillFieldAccess fields) {
        if (fields.hidden().isEmpty() && fields.readOnly().isEmpty()) {
            return page;
        }
        var entities = page.entities().stream().map(entity -> new Section(entity.id(), entity.key(), entity.name(),
                entity.fields().stream().map(field -> field.limit(!fields.readable(field.id()) ? "HIDDEN" : !fields.writable(field.id()) ? "READ_ONLY" : null)).toList(), entity.parentEntryId(), entity.parentQuantityFieldId(), entity.quantityFieldId())).toList();
        var plugins = page.plugins().stream().filter(binding -> (binding.triggerId() == null || fields.readable(binding.triggerId()))
                && binding.bindings().values().stream().allMatch(fields::readable)).toList();
        var rules = page.rules() == null ? null : page.rules().stream().filter(rule -> BillFieldSecurity.visible(rule, fields.hidden())).toList();
        return new BillRuntimeVO.Page(page.objectKey(), page.name(), entities, page.layout(), page.listFields(),
                page.operations(), plugins, page.listView(), page.workflowEnabled(), page.masterData(), page.automaticNumber(), page.attachments(), page.dataPolicy(), rules, page.commands());
    }

    static BillRuntimeVO.Page page(BillDefinitionForm model) {
        return page(model, List.of());
    }

    static BillRuntimeVO.Page page(BillDefinitionForm model, List<String> permissions) {
        var sections = model.entities().stream().map(entity -> new Section(entity.id(), entity.key(), entity.name(), entity.fields().stream().map(BillPageProjection::field).toList(), entity.parentEntryId(), entity.parentQuantityFieldId(), entity.quantityFieldId())).toList();
        var handlers = model.plugins().stream().filter(binding -> binding.enabled() && (binding.event().startsWith("form.") || binding.event().startsWith("list."))).toList();
        return new BillRuntimeVO.Page(model.objectKey(), model.name(), sections, model.layout(), model.listFields(), model.operations(), handlers, list(model.listView()), model.workflowEnabled(), model.masterData(), model.numbering() != null, model.attachments(), model.dataPolicy(),
                model.rules() == null ? null : model.rules().stream().filter(item -> Boolean.TRUE.equals(item.enabled())).toList(),
                model.commands() == null
                        ? null
                        : model.commands().stream().filter(item -> Boolean.TRUE.equals(item.enabled()) && permissions.contains(item.permission()))
                                .map(item -> new BillRuntimeVO.Command(item.id(), item.name(), item.operation(), item.positions(), item.icon(), item.enabledWhen(), item.batchMode(), BillRemainingPlan.KEY.equals(item.handler()))).toList());
    }

    static BillRuntimeVO.Page approval(BillDefinitionForm model) {
        // 阅读历史材料只需要表单布局，不能重新加载列表、操作或当前客户端插件。
        var page = page(model);
        return new BillRuntimeVO.Page(page.objectKey(), page.name(), page.entities(), page.layout(),
                List.of(), List.of(), List.of(), null, true, null, null, model.attachments(), null, null, null);
    }

    private static BillListView list(BillListView view) {
        if (view == null) {
            return null;
        }
        return new BillListView(view.columns(), view.quick(), view.match(), view.common(), view.advanced(), List.of(), view.defaultFilters(), view.detailId(), view.sortId(), view.sortOrder(), view.separateRows());
    }

    private static Field field(BillDefinitionForm.Field field) {
        return new Field(field.id(), field.key(), field.name(), field.type(), field.required(), field.maxLength(), field.precision(), field.scale(), field.category(), field.options(), field.target(), rules(field.rules()), field.objectRef(), null);
    }

    private static BillFieldRules rules(BillFieldRules rules) {
        if (rules == null) {
            return null;
        }
        var filter = rules.filter();
        var dependency = filter == null || filter.fieldId() == null ? null : new BillFieldRules.Filter(filter.attribute(), filter.operator(), null, filter.fieldId());
        return new BillFieldRules(rules.minLength(), rules.min(), rules.max(), rules.minFieldId(), rules.maxFieldId(), rules.defaultValue(), rules.defaultSource(), rules.defaultFieldId(), rules.sumFieldId(), rules.readOnly(), rules.hidden(), rules.submitRequired(), rules.visibleWhen(), rules.requiredWhen(), rules.readOnlyWhen(), rules.minCount(), rules.maxCount(), rules.display(), dependency, rules.referenceProperty(), null, rules.onlyEmpty(), BillSelectionPlan.inputs(rules.selection()), rules.selection() == null ? null : rules.selection().applyToList());
    }
}
