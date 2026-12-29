package sm.domain.sys.development.billconversion.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Value;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;

/** 对所有分支中的资料常量复用候选权限。未命中的分支也不能发布失效的资料。 */
final class ConversionConstants {
    private ConversionConstants() {
    }

    static void validate(BillObjectGateway gateway, ConversionSnapshot snapshot, List<ConversionIssueVO> issues) {
        var target = snapshot.target();
        for (var mapping : snapshot.rule().mappings()) {
            var location = mapping.target();
            var fields = "head".equals(location.scope()) ? target.fields() : target.entries().stream().filter(item -> item.id().equals(location.scope())).findFirst().orElseThrow().fields();
            if (fields.stream().noneMatch(field -> field.id().equals(location.fieldId()) && "BASIC".equals(field.target()))) {
                continue;
            }
            Set<Long> ids = new LinkedHashSet<>();
            collect(mapping.value(), ids);
            if (ids.isEmpty()) {
                continue;
            }
            if (!"METADATA".equals(target.definitionSource()) || ids.size() > 100 || !gateway.constantPage(target.objectKey(), target.version(), location.scope(), location.fieldId(),
                    new BillConstantQuery(1, 100, null, null, List.copyOf(ids))).records().stream().map(item -> item.id()).toList().containsAll(ids)) {
                issues.add(new ConversionIssueVO(location.scope(), location.fieldId(), null, "基础资料不存在、超出可选范围或超过100项"));
            }
        }
    }

    private static void collect(Value value, Set<Long> ids) {
        if (value == null) {
            return;
        }
        if ("CONDITION".equals(value.kind())) {
            value.branches().forEach(branch -> collect(branch.value(), ids));
            collect(value.otherwise(), ids);
        } else if ("LITERAL".equals(value.kind())) {
            var values = value.literal() instanceof List<?> many ? many : List.of(value.literal());
            values.forEach(item -> ids.add(Long.valueOf(item.toString())));
        }
    }
}
