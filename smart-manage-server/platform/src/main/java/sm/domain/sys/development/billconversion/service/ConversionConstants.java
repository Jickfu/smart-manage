package sm.domain.sys.development.billconversion.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Target;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Value;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 对所有分支中的资料常量复用候选权限。未命中的分支也不能发布失效的资料。 */
final class ConversionConstants {
    private ConversionConstants() {
    }

    static void validate(BillObjectGateway gateway, ConversionSnapshot snapshot, List<ConversionIssueVO> issues) {
        var target = snapshot.target();
        for (var mapping : snapshot.rule().mappings()) {
            var location = mapping.target();
            if (!basic(target, location)) {
                continue;
            }
            Set<Long> ids = new LinkedHashSet<>();
            visit(mapping.value(), "", (value, branch) -> ids.add(Long.valueOf(value.toString())));
            if (ids.isEmpty()) {
                continue;
            }
            if (!"METADATA".equals(target.definitionSource()) || ids.size() > 100 || !gateway.constantPage(target.objectKey(), target.version(), location.scope(), location.fieldId(),
                    new BillConstantQuery(1, 100, null, null, List.copyOf(ids))).records().stream().map(item -> item.id()).toList().containsAll(ids)) {
                issues.add(new ConversionIssueVO(location.scope(), location.fieldId(), null, "基础资料不存在、超出可选范围或超过100项"));
            }
        }
    }

    /** 跨库不能按数值内码匹配资料。未支持编码映射前明确定位并拒绝，不能用目标库的同号记录替代。 */
    static void requirePortable(ConversionSnapshot snapshot, String number) {
        for (var mapping : snapshot.rule().mappings()) {
            var location = mapping.target();
            if (basic(snapshot.target(), location)) {
                visit(mapping.value(), "", (value, branch) -> {
                    throw new BizException(ResultEnum.PARAM_ERROR, "转换规则 " + number + " 的 " + location.scope() + "." + location.fieldId() + branch + " 使用本地基础资料固定值，不能跨环境交付");
                });
            }
        }
    }

    private static boolean basic(BillDescriptor target, Target location) {
        var fields = "head".equals(location.scope()) ? target.fields() : target.entries().stream().filter(item -> item.id().equals(location.scope())).findFirst().orElseThrow().fields();
        return fields.stream().anyMatch(field -> field.id().equals(location.fieldId()) && "BASIC".equals(field.target()));
    }

    private static void visit(Value value, String path, BiConsumer<Object, String> action) {
        if (value == null) {
            return;
        }
        if ("CONDITION".equals(value.kind())) {
            for (int index = 0; index < value.branches().size(); index++) {
                visit(value.branches().get(index).value(), " 条件分支 " + (index + 1), action);
            }
            visit(value.otherwise(), " 其余情况", action);
        } else if ("LITERAL".equals(value.kind()) && value.literal() != null) {
            var values = value.literal() instanceof List<?> many ? many : List.of(value.literal());
            values.forEach(item -> action.accept(item, path));
        }
    }
}
