package sm.domain.sys.development.billdesign.service;

import java.util.Map;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillFormPlugin;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Binding;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 触发对象由事件决定，引用属性值与分录上下文只能在所属实体中绑定。 */
final class BillUiEvents {
    private static final Set<String> FORM = Set.of("form.init", "form.change", "form.unload");
    private static final Set<String> LIST = Set.of("list.beforeQuery", "list.afterQuery", "list.selectionChanged", "list.beforeOpen", "list.afterClose");

    static boolean form(String event) {
        return FORM.contains(event) || event.startsWith("form.") && BillFormPlugin.extended(event);
    }

    static boolean list(String event) {
        return LIST.contains(event) || event.startsWith("list.") && BillFormPlugin.extended(event);
    }

    private BillUiEvents() {
    }

    static String owner(BillDefinitionForm model, Binding plugin, Map<String, String> owners, Set<String> entities) {
        var event = plugin.event();
        String head = model.entities().getFirst().id();
        String trigger = plugin.triggerId();
        if (form(event) && event.endsWith("Row")) {
            check(trigger != null && !head.equals(trigger) && entities.contains(trigger), "分录事件需要指定有效分录");
            return trigger;
        }
        if (Set.of("form.beforeReference", "form.afterReference").contains(event)) {
            check(trigger != null && model.entities().stream().flatMap(section -> section.fields().stream())
                    .anyMatch(field -> field.id().equals(trigger) && Set.of("BASIC", "USER", "ORG", "REFERENCE", "MULTI_REFERENCE").contains(field.type())), "引用事件须绑定引用字段");
            return owners.get(trigger);
        }
        if (form(event) && (event.endsWith("Upload") || event.endsWith("Attachment"))) {
            check(model.attachments() != null, "绑定附件事件前请启用附件");
        }
        if (trigger != null) {
            check("form.change".equals(event) && owners.containsKey(trigger), "触发字段已失效或事件不匹配");
            return owners.get(trigger);
        }
        return head;
    }
}
