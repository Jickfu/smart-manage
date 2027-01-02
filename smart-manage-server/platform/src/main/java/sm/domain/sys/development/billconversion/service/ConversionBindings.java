package sm.domain.sys.development.billconversion.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Filter;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Target;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Value;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 保存草稿只检查绑定关系。定义变更后仍保留已删除的源字段标识，由编译诊断引导重绑。 */
record ConversionBindings(BillDescriptor source, BillDescriptor target, FormulaCatalog functions) {
    void verify(ConversionRuleForm rule) {
        checkValue(rule.bizDate(), null);
        checkFilter(rule.condition(), null);
        Map<String, List<Field>> fields = new HashMap<>();
        fields.put("head", target.fields());
        target.entries().forEach(entry -> fields.put(entry.id(), entry.fields()));
        Map<String, String> sources = new HashMap<>();
        for (var entry : rule.entries()) {
            String id = entry.targetEntryId();
            check(!"head".equals(id) && fields.containsKey(id) && !sources.containsKey(id), "目标分录不存在或关联重复");
            if ("EACH".equals(entry.mode())) {
                checkFilter(entry.filter(), entry.sourceEntryId());
                if (entry.targetQuantityFieldId() != null) {
                    check(fields.get(id).stream().anyMatch(field -> field.id().equals(entry.targetQuantityFieldId()) && field.writable()),
                            "目标数量字段不存在、不属于当前分录或不可写");
                }
            }
            sources.put(id, entry.sourceEntryId());
        }
        Set<Target> mapped = new HashSet<>();
        for (var mapping : rule.mappings()) {
            var location = mapping.target();
            check(mapped.add(location), "同一目标字段只能映射一次");
            var field = fields.getOrDefault(location.scope(), List.of()).stream().filter(candidate -> candidate.id().equals(location.fieldId())).findFirst()
                    .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "目标字段不存在或不属于该实体"));
            check(field.writable(), "目标维护的字段不允许映射");
            String scope = sources.get(location.scope());
            check("head".equals(location.scope()) || scope != null, "未关联的分录不能配置字段映射");
            if (mapping.aggregate() != null) {
                check("head".equals(location.scope()), "仅单头可以聚合源分录");
                scope = mapping.aggregate().sourceEntryId();
                checkFilter(mapping.aggregate().filter(), scope);
            }
            checkConstants(target, field, mapping.value());
            checkValue(mapping.value(), scope);
        }
    }

    static void checkConstants(BillDescriptor target, Field field, Value value) {
        if (field.target() == null || value == null) {
            return;
        }
        if ("CONDITION".equals(value.kind())) {
            value.branches().forEach(branch -> checkConstants(target, field, branch.value()));
            checkConstants(target, field, value.otherwise());
        } else if ("LITERAL".equals(value.kind())) {
            check("METADATA".equals(target.definitionSource()) && "BASIC".equals(field.target()) && field.filterFieldId() == null, "仅支持无同行依赖且已开放候选的基础资料常量");
        }
    }

    private void checkFilter(Filter filter, String scope) {
        if (filter == null) {
            return;
        }
        for (var condition : filter.conditions()) {
            Value left = condition.left();
            checkValue(left, scope);
            if (left != null && condition.right() != null) {
                check(!ConversionExpressions.readsIdentity(left), "不允许使用实例标识比较");
                if ("FIELD".equals(left.kind()) && left.propertyId() == null) {
                    check(fields(left.scope()).stream().noneMatch(field -> field.id().equals(left.fieldId()) && field.target() != null), "引用请使用编码或名称比较");
                }
            }
        }
    }

    private List<Field> fields(String scope) {
        return "head".equals(scope) ? source.fields() : source.entries().stream().filter(item -> item.id().equals(scope)).findFirst().map(BillDescriptor.Entry::fields).orElse(List.of());
    }

    private void checkValue(Value value, String scope) {
        if (value == null) {
            return;
        }
        if ("FIELD".equals(value.kind())) {
            check(value.scope() == null || "head".equals(value.scope()) || value.scope().equals(scope) ||
                    source.entries().stream().anyMatch(item -> item.id().equals(scope) && value.scope().equals(item.parentEntryId())), "仅可读取单头和当前关联的源分录及其父行");
        } else if ("CONDITION".equals(value.kind())) {
            for (var branch : value.branches()) {
                checkFilter(branch.condition(), scope);
                checkValue(branch.value(), scope);
            }
            checkValue(value.otherwise(), scope);
        } else if ("FUNCTION".equals(value.kind())) {
            if (value.formula() != null) {
                // 允许参数取值尚未填完，但不能把损坏或冒名的在线公式写入宿主快照。
                functions.require(value.key(), value.formula());
            }
            value.arguments().forEach(argument -> checkValue(argument, scope));
        }
    }
}
