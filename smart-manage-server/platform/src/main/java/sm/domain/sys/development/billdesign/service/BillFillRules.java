package sm.domain.sys.development.billdesign.service;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.domain.sys.development.formula.contract.PublishedFormula;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 回填仅接受同一旧行的输入，不能串联本次回填的结果或执行包内脚本。 */
@Component
@RequiredArgsConstructor
class BillFillRules {
    private final FormulaCatalog functions;
    private final ObjectProvider<PublishedFormula> published;
    private final BillObjectReferences references;

    Function<Map<String, Object>, Object> bind(BillDefinitionForm installed, BillDefinitionForm next, Section old, Field target, Fill fill, Set<String> targets, long org) {
        check(!next.hasMasterData() && installed.operations().contains("save") && next.operations().contains("save"), "只允许处理可维护的暂存单据");
        check(!BillFieldChecks.multiple(target) && BillFieldChecks.acceptsDraftValue(target) && !BillRulePlan.calculated(next, target.id())
                && !target.equals(BillDataPolicies.owner(next)) && !protectedField(next, target.id()) && !protectedField(installed, target.id()), "系统维护、锁定或多选字段不支持通用回填");
        for (var original : old.fields()) {
            if (original.id().equals(target.id())) {
                check(BillFieldChecks.acceptsDraftValue(original) && !BillRulePlan.calculated(installed, original.id()), "原字段受保护，不能自动回填");
            }
        }
        boolean reference = BillReferenceSource.target(target) != null;
        if (reference) {
            check("BASIC".equals(BillReferenceSource.target(target)) || target.objectRef() != null && references.masterData(target.objectRef()), "仅支持按编码或同行字段补齐基础资料");
        }
        var sources = fill.sources().stream().map(id -> BillFieldChecks.find(old, id)).toList();
        check(sources.stream().noneMatch(field -> targets.contains(field.id())), "回填不能依赖本次其他回填结果");
        switch (fill.mode()) {
            case "CODE" -> {
                check(reference, "请为基础资料选择编码映射");
                String code = fill.value();
                String id = references.numberIds(target, org, Set.of(code)).get(code);
                check(id != null, "基础资料编码不存在、已停用或不在当前组织范围内");
                return values -> id;
            }
            case "FIELD" -> {
                var source = sources.getFirst();
                check(BillFieldChecks.sameKind(source, target), "同行来源字段类型或引用目标不一致");
                return values -> values.get(source.key());
            }
            case "FIXED" -> {
                check(!reference, "引用字段须提供资料编码，不能指定本地标识");
                Object fixed = fill.value();
                if ("BOOLEAN".equals(target.type())) {
                    check(Set.of("true", "false").contains(fill.value()), "布尔值无效");
                    fixed = Boolean.valueOf(fill.value());
                }
                check(BillValues.valid(target, fixed), "固定值与字段类型、长度、精度或有效枚举不符");
                Object result = fixed;
                return values -> result;
            }
            case "FORMULA" -> {
                check(!reference, "公式不能直接写入引用");
                String key = fill.value();
                var definition = key.startsWith("custom.") ? published.getObject().published(key) : null;
                check(Objects.equals(fill.digest(), definition == null ? null : definition.digest()), "公式版本与已确认的内容不一致");
                var function = functions.compile(key, definition);
                var signature = function.signature();
                check(Set.of("BUILTIN", "FORMULA").contains(signature.kind()) && target.type().equals(signature.returnType()) && sources.size() == signature.parameters().size(), "请选择返回类型一致的已发布纯公式或内置函数");
                for (int index = 0; index < sources.size(); index++) {
                    check(sources.get(index).type().equals(signature.parameters().get(index).type()), "公式参数类型不一致");
                }
                return values -> function.apply(sources.stream().map(field -> values.get(field.key())).toList());
            }
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "不支持的回填方式");
        }
    }

    private static boolean protectedField(BillDefinitionForm model, String fieldId) {
        return model.sourceLockedFields() != null && model.sourceLockedFields().contains(fieldId)
                || BillAccumulators.eligible(model).contains(fieldId)
                || model.plugins().stream().anyMatch(binding -> Boolean.TRUE.equals(binding.enabled()) && binding.event().startsWith("save.") && binding.bindings().containsValue(fieldId));
    }
}
