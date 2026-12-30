package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;

import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.FieldType;

/** 仅用可复现的命中证据阻断并列，不用表达式文本相等推断复杂条件的可满足性。 */
final class ReviewConflicts {
    private ReviewConflicts() {
    }

    static String find(WorkflowBusiness business, List<BindingEntity> scoped) {
        var priorities = new HashSet<Integer>();
        if (scoped.stream().allMatch(item -> priorities.add(item.getPriority()))) {
            return "";
        }
        Set<Map<String, String>> samples = new LinkedHashSet<>();
        samples.add(Map.of());
        for (var item : scoped) {
            if (item.getCondition() == null || item.getCondition().isBlank()) {
                continue;
            }
            collect(FlowRules.readCondition(item.getCondition()), business, samples);
        }
        for (var sample : samples) {
            try {
                var winners = SubmissionService.highest(scoped, business, sample);
                if (winners.size() > 1) {
                    String names = winners.stream().map(BindingEntity::getName).collect(Collectors.joining("、"));
                    return "审批方案冲突，存在多个相同最高优先级的方案（" + winners.getFirst().getPriority() + "）" + names
                            + (sample.isEmpty() ? "" : " · 边界样例 " + sample);
                }
            } catch (BizException incomplete) {
                // 合成的单字段样例不能满足全部输入要求，留给手工样例及运行时判定。
                continue;
            }
        }
        return "";
    }

    // 设计器通常给单条件也套一层分组。叶子只提供样例，冲突结论仍由完整条件树和当前有效的最高优先级决定。
    private static void collect(JsonNode rule, WorkflowBusiness business, Set<Map<String, String>> samples) {
        if (rule.has("rules")) {
            rule.path("rules").forEach(child -> collect(child, business, samples));
            return;
        }
        if (rule.has("collection") || FlowRules.has(rule, "valueField")) {
            return;
        }
        String field = rule.path("field").asText();
        String bound = Set.of("EMPTY", "NOT_EMPTY").contains(rule.path("operator").asText()) ? "" : rule.path("value").asText("");
        if (business.conditionFields().get(field) == FieldType.NUMBER) {
            var value = bound.isBlank() ? BigDecimal.ZERO : FlowRules.number(bound);
            var step = value.ulp().movePointLeft(1);
            for (var example : List.of(value, value.add(step), value.subtract(step))) {
                samples.add(Map.of(field, example.toPlainString()));
            }
        } else {
            samples.add(Map.of(field, bound));
            samples.add(Map.of(field, bound + "示例"));
        }
    }
}
