package sm.domain.workflow.process.flow.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;

/** 流程包只接受能够逐项解释的图属性。新增设计属性必须先明确跨环境语义。 */
final class DeliveryModel {
    private static final Set<String> GRAPH = Set.of("schemaVersion", "nodes", "edges", "variables");
    private static final Set<String> NODE = Set.of("id", "name", "type", "x", "y", "leaders", "participantVariable", "mode", "numerator", "denominator", "message",
            "enterMessage", "leaveMessage", "messageTemplate", "enterMessageTemplate", "leaveMessageTemplate", "service", "serviceInputs", "serviceOutput", "output",
            "userNumbers", "roleNumbers");
    private static final Set<String> EDGE = Set.of("id", "source", "target", "sourcePort", "targetPort", "label", "priority", "isDefault", "condition", "vertices");
    private static final Set<String> RULE = Set.of("logic", "rules", "field", "operator", "value", "valueField", "collection", "aggregate", "filter");
    private static final Set<String> VARIABLE = Set.of("key", "name", "type", "source", "defaultValue", "allowNotice", "participantNumbers");

    private DeliveryModel() {
    }

    static void fields(JsonNode object, Set<String> allowed, String location) {
        check(object.isObject(), location + " 格式无效");
        for (var property : object.properties()) {
            check(allowed.contains(property.getKey()), location + " 存在不可交付的属性 " + property.getKey());
        }
    }

    static void validate(ObjectNode model, Set<String> references, List<String> details) {
        fields(model, GRAPH, "流程图");
        check(model.path("schemaVersion").isInt() && model.path("schemaVersion").asInt() == 2, "交付需要当前格式的流程图");
        FlowGraph.validateStructure(FlowRules.write(model));
        var identifiers = new HashSet<>(references);
        identifiers.add("billId");
        for (var node : model.path("nodes")) {
            String location = "节点 " + node.path("name").asText();
            check(!"script".equals(node.path("type").asText()) && !node.has("script"), location + " 包含脚本，不能随应用方案交付");
            fields(node, NODE, location);
            if (has(node, "participantVariable")) {
                identifiers.add(node.path("participantVariable").asText());
            }
        }
        for (var variable : model.path("variables")) {
            String key = variable.path("key").asText();
            fields(variable, VARIABLE, "变量 " + key);
            if (details != null && has(variable, "source")) {
                details.add("变量 " + key + " ← 单据字段 " + variable.path("source").asText());
            }
            if (identifiers.contains(variable.path("source").asText())) {
                identifiers.add(key);
            }
            check(!identifiers.contains(key) || !has(variable, "defaultValue"), "变量 " + key + " 的默认值包含本地引用，请先调整");
        }
        // 单据的引用字段进入流程后是文本。仅追踪有明确来源的引用，普通文本和金额不做数字替换。
        for (var edge : model.path("edges")) {
            String location = "连线 " + edge.path("id").asText();
            fields(edge, EDGE, location);
            for (var vertex : edge.path("vertices")) {
                fields(vertex, Set.of("x", "y"), location + " 折点");
            }
            if (edge.has("condition")) {
                validateCondition(edge.path("condition"), location, "", identifiers, details);
            }
        }
    }

    private static void validateCondition(JsonNode rule, String location, String prefix, Set<String> identifiers, List<String> details) {
        fields(rule, RULE, location + " 条件");
        String field = (rule.has("collection") ? rule.path("collection").asText() + "." : prefix) + rule.path("field").asText();
        check(!identifiers.contains(field) || !has(rule, "value"), location + " 的 " + field + " 条件包含本地引用，请改用字段比较");
        if (details != null && has(rule, "field")) {
            details.add(location + " · 条件引用 " + field + (has(rule, "valueField") ? "、" + prefix + rule.path("valueField").asText() : ""));
        }
        for (var child : rule.path("rules")) {
            validateCondition(child, location, prefix, identifiers, details);
        }
        if (rule.has("filter")) {
            validateCondition(rule.path("filter"), location, rule.path("collection").asText() + ".", identifiers, details);
        }
    }
}
