package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

import sm.system.workflow.WorkflowBusiness.FieldType;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.number;

/** 同一个筛选组只读取一行，独立存在条件才允许分别命中不同行。 */
final class DetailConditions {
    private DetailConditions() {
    }

    static void validate(JsonNode rule, Map<String, Map<String, FieldType>> definitions, int depth) {
        var columns = definitions.get(rule.path("collection").asText());
        check(columns != null, "不存在该单据明细集合");
        String aggregate = rule.path("aggregate").asText();
        check(Set.of("ANY", "ALL", "COUNT", "SUM", "MIN", "MAX").contains(aggregate), "未知的明细判断方式");
        if (rule.hasNonNull("filter")) {
            FlowRules.validate(rule.path("filter"), columns, Map.of(), depth + 1);
        }
        if ("ANY".equals(aggregate) || "ALL".equals(aggregate)) {
            check(rule.hasNonNull("filter"), "存在或全部判断须指定同行条件");
            return;
        }
        if (!"COUNT".equals(aggregate)) {
            check(columns.get(rule.path("field").asText()) == FieldType.NUMBER, "请选择可汇总的数值列");
        }
        check(!FlowRules.has(rule, "valueField"), "明细统计请与固定数值比较");
        String operator = rule.path("operator").asText();
        check(Set.of("EQ", "NE", "GT", "GE", "LT", "LE", "EMPTY", "NOT_EMPTY").contains(operator), "明细统计比较方式无效");
        if (!Set.of("EMPTY", "NOT_EMPTY").contains(operator)) {
            number(rule.path("value").asText());
        }
    }

    static List<Map<String, Object>> rows(Object input, Map<String, FieldType> columns) {
        var result = new ArrayList<Map<String, Object>>();
        if (input == null || input instanceof String raw && raw.isBlank()) {
            return result;
        }
        var array = FlowRules.read(input instanceof String data ? data : FlowRules.write(input));
        check(array.isArray() && array.size() <= 1000, "明细输入须为不超过1000行的数组");
        for (JsonNode entry : array) {
            check(entry.isObject(), "明细行格式无效");
            var row = new LinkedHashMap<String, Object>();
            entry.properties().forEach(field -> {
                String key = field.getKey();
                check(columns.containsKey(key) && field.getValue().isValueNode(), "明细字段未声明或格式无效");
                if (!field.getValue().isNull() && !field.getValue().asText().isBlank()) {
                    JsonNode value = field.getValue();
                    row.put(key, columns.get(key) == FieldType.NUMBER ? number(value.isNumber() ? value.decimalValue() : value.asText()) : value.asText());
                }
            });
            result.add(row);
        }
        return result;
    }

    static boolean matches(JsonNode rule, Map<String, Map<String, FieldType>> definitions, Map<String, ?> inputs) {
        String key = rule.path("collection").asText();
        String aggregate = rule.path("aggregate").asText();
        var columns = definitions.get(key);
        var rows = rows(inputs.get(key), columns);
        int count = 0;
        BigDecimal value = "SUM".equals(aggregate) ? BigDecimal.ZERO : null;
        for (var row : rows) {
            if (rule.hasNonNull("filter") && !FlowRules.matches(rule.path("filter"), columns, Map.of(), row)) {
                continue;
            }
            count++;
            if (Set.of("SUM", "MIN", "MAX").contains(aggregate)) {
                Object raw = row.get(rule.path("field").asText());
                if (raw == null) {
                    continue;
                }
                BigDecimal amount = number(raw);
                value = switch (aggregate) {
                    case "SUM" -> value.add(amount);
                    case "MIN" -> value == null ? amount : value.min(amount);
                    default -> value == null ? amount : value.max(amount);
                };
            }
        }
        if ("ANY".equals(aggregate)) {
            return count > 0;
        }
        if ("ALL".equals(aggregate)) {
            return count > 0 && count == rows.size();
        }
        if ("COUNT".equals(aggregate)) {
            value = BigDecimal.valueOf(count);
        }
        String operator = rule.path("operator").asText();
        if ("EMPTY".equals(operator) || "NOT_EMPTY".equals(operator)) {
            return "EMPTY".equals(operator) == (value == null);
        }
        return value != null && FlowRules.compare(value.compareTo(number(rule.path("value").asText())), operator);
    }
}
