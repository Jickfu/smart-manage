package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 资料的结构与所属组织策略影响存量行和引用范围，设计发布和方案安装共用相同校验。 */
final class MasterDataChecks {
    private static final Set<String> ACTIONS = Set.of("save", "enable", "disable");
    private static final Set<String> PUBLIC_TYPES = Set.of("TEXT", "INTEGER", "DECIMAL", "DATE", "DATETIME", "BOOLEAN", "ENUM");

    private MasterDataChecks() {
    }

    static void validate(BillDefinitionForm model, boolean complete) {
        var spec = model.masterData();
        check(!model.workflowEnabled() && model.entities().size() == 1, "基础资料只支持主实体，不能启用审批");
        check(spec.structure() != null && Set.of("FLAT", "TREE", "GROUPED").contains(spec.structure())
                && spec.scope() != null && Set.of("ORGANIZATION", "GLOBAL").contains(spec.scope()), "请核对资料结构与使用范围");
        check(model.operations().size() == ACTIONS.size() && new HashSet<>(model.operations()).equals(ACTIONS),
                "基础资料须配置保存、启用和停用操作");
        check(model.plugins().stream().allMatch(item -> item != null && item.event() != null
                && (item.event().startsWith("form.") || item.event().startsWith("list.") || item.event().startsWith("save.")
                        || BillPlugins.STATE_EVENTS.contains(item.event()))),
                "基础资料只能使用界面、列表、保存和启停插件");
        var fields = model.entities().getFirst().fields();
        var lookup = spec.lookupFields();
        check(lookup != null && lookup.size() <= 20 && new HashSet<>(lookup).size() == lookup.size()
                && lookup.stream().allMatch(id -> id != null && !id.isBlank()), "选择界面最多可公开20个不重复的标量字段");
        if (!complete) {
            return;
        }
        check(fields.stream().anyMatch(field -> "name".equals(field.key()) && "name".equals(field.column())
                && "TEXT".equals(field.type()) && required(field)), "资料必须保留可见、必填的名称文本字段 name");
        for (var field : fields) {
            check(!"enabled".equals(field.column()) && !"enabled".equals(field.key()), "启用状态是系统字段");
            var rules = field.rules();
            check(rules == null || !"BIZ_DATE".equals(rules.defaultSource()) && !Boolean.TRUE.equals(rules.submitRequired()),
                    "资料不支持业务日期默认值和仅提交时必填");
        }
        for (String id : lookup) {
            var field = BillFieldChecks.find(model.entities().getFirst(), id);
            check(!"name".equals(field.key()) && PUBLIC_TYPES.contains(field.type()) && BillReferenceSource.target(field) == null,
                    "选择列不能重复名称或公开关联对象");
        }
        check(spec.grouped() == (spec.groupFieldId() != null), "仅分组资料必须指定分组字段");
        if (spec.grouped()) {
            var group = BillFieldChecks.find(model.entities().getFirst(), spec.groupFieldId());
            check("REFERENCE".equals(group.type()) && group.objectRef() != null && required(group)
                    && !Boolean.TRUE.equals(group.objectRef().leafOnly()) && (group.rules() == null || group.rules().filter() == null && group.rules().selection() == null),
                    "分组应绑定可见必填的树形资料单选字段，不能另设末级或过滤条件");
        }
    }

    private static boolean required(Field field) {
        var rules = field.rules();
        return Boolean.TRUE.equals(field.required()) && (rules == null || !Boolean.TRUE.equals(rules.hidden())
                && rules.visibleWhen() == null && !Boolean.TRUE.equals(rules.readOnly()) && rules.readOnlyWhen() == null);
    }

    static void reference(BillDefinitionForm model, Field field, BillDescriptor target) {
        var spec = model.masterData();
        if (spec == null || !field.id().equals(spec.groupFieldId())) {
            return;
        }
        check("METADATA".equals(target.definitionSource()) && target.masterData() != null && target.masterData().tree(),
                "分组必须引用已发布的树形基础资料");
        check(!spec.global() || target.masterData().global(), "全局共享的资料必须使用全局共享的分组");
    }

    static void compatible(BillDefinitionForm installed, BillDefinitionForm next) {
        if (installed == null) {
            return;
        }
        check(installed.hasMasterData() == next.hasMasterData(), "已发布对象不能更换业务类型");
        var previous = installed.masterData();
        var current = next.masterData();
        if (previous != null) {
            check(previous.structure().equals(current.structure()) && previous.scope().equals(current.scope())
                    && Objects.equals(previous.groupFieldId(), current.groupFieldId()), "已发布资料不能更换结构、使用范围或分组来源");
        }
    }
}
