package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowBusiness.FieldType;

/** 方案选择和图内分支共用的类型化条件，表达式不能直接访问数据库或执行脚本。 */
final class FlowRules {
    private static final int MAX_JSON_LENGTH = 524288;
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    private FlowRules() {
    }

    static BizException invalid(String message) {
        return new BizException(ResultEnum.PARAM_ERROR, message);
    }

    static void check(boolean valid, String message) {
        if (!valid) {
            throw invalid(message);
        }
    }

    static void affected(int count) {
        if (count != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "记录已变化，请刷新后再操作");
        }
    }

    static void expected(Integer actual, Integer version) {
        if (actual == null || !actual.equals(version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "版本已变化，请刷新后再操作");
        }
    }

    static String text(String value, String name, int max) {
        check(value != null && !value.isBlank() && value.length() <= max, name + "不能为空且最多" + max + "个字符");
        return value.trim();
    }

    static JsonNode read(String source) {
        check(source != null && source.length() <= MAX_JSON_LENGTH, "流程数据为空或超过限制");
        try {
            return JSON.readTree(source);
        } catch (JsonProcessingException exception) {
            throw invalid("无法解析流程数据");
        }
    }

    static String write(Object data) {
        try {
            // 单个字段、明细都合格时，合并后的流程变量仍可能超限。写入前保证下一步能读回。
            String encoded = JSON.writeValueAsString(data);
            check(encoded.length() <= MAX_JSON_LENGTH, "流程数据超过" + MAX_JSON_LENGTH + "个字符，请减少内容");
            return encoded;
        } catch (JsonProcessingException exception) {
            throw invalid("无法保存流程数据");
        }
    }

    static Map<String, Object> variables(String source) {
        return JSON.convertValue(read(source), new TypeReference<LinkedHashMap<String, Object>>() {
        });
    }

    static BigDecimal number(Object value) {
        try {
            // JSON 数字经反序列化可能使用科学记数法，业务输入文本仍只接受普通十进制格式。
            if (value instanceof BigDecimal decimal) {
                check(decimal.precision() <= 100 && Math.abs((long) decimal.scale()) <= 100, "数值超出范围");
                return decimal;
            }
            String text = String.valueOf(value);
            check(text.length() <= 100 && text.matches("[-+]?[0-9]+(?:[.][0-9]+)?"), "请输入有效十进制数");
            return new BigDecimal(text);
        } catch (NumberFormatException error) {
            throw invalid("数值无效");
        }
    }

    static boolean has(JsonNode node, String field) {
        return !node.path(field).asText("").isBlank();
    }

    static void textProperties(JsonNode value, String... keys) {
        for (String key : keys) {
            check(!value.has(key) || value.path(key).isTextual(), "属性应为文本：" + key);
        }
    }

    static JsonNode readCondition(String source) {
        var condition = read(source);
        prepareCondition(condition, 0);
        return condition;
    }

    static String editableCondition(String source) {
        // 启动匹配将空白视为无限制，管理页不能将历史空白文本当成 JSON 条件树。
        return source == null || source.isBlank() ? null : write(readCondition(source));
    }

    // 草稿可以暂缺比较值。数字常量在进入编辑器前转成精确的十进制文本，避免浏览器回存时舍入。
    static void prepareCondition(JsonNode rule, int depth) {
        check(depth <= 10 && rule.isObject(), "条件分组无效或过深");
        textProperties(rule, "logic", "field", "operator", "valueField", "collection", "aggregate");
        if (rule.has("rules")) {
            JsonNode children = rule.path("rules");
            check(!rule.has("collection") && children.isArray() && children.size() <= 100, "条件组格式无效");
            for (var child : children) {
                prepareCondition(child, depth + 1);
            }
        }
        if (rule.has("filter")) {
            check(rule.has("collection"), "只有明细条件可设置行过滤");
            prepareCondition(rule.path("filter"), depth + 1);
        }
        check(!rule.has("value") || rule.path("value").isTextual() || rule.path("value").isNumber(), "比较值格式无效");
        if (rule.path("value").isNumber()) {
            ((ObjectNode) rule).put("value", number(rule.path("value").decimalValue()).toPlainString());
        }
    }

    static void validate(JsonNode condition, Map<String, FieldType> fields, Map<String, Map<String, FieldType>> details, int depth) {
        check(depth <= 10 && condition.isObject(), "条件分组无效或过深");
        if (condition.has("collection")) {
            DetailConditions.validate(condition, details, depth);
            return;
        }
        if (condition.has("rules")) {
            JsonNode rows = condition.path("rules");
            check(Set.of("AND", "OR").contains(condition.path("logic").asText()) && rows.isArray() && !rows.isEmpty() && rows.size() <= 100, "条件组缺少有效条件");
            for (JsonNode row : rows) {
                validate(row, fields, details, depth + 1);
            }
            return;
        }
        String field = condition.path("field").asText();
        FieldType type = fields.get(field);
        check(type != null, "条件引用的字段不存在：" + field);
        String operator = condition.path("operator").asText();
        if (Set.of("EMPTY", "NOT_EMPTY").contains(operator)) {
            return;
        }
        check(Set.of("EQ", "NE").contains(operator) || type == FieldType.NUMBER && Set.of("GT", "GE", "LT", "LE").contains(operator), "字段不支持所选比较方式");
        if (has(condition, "valueField")) {
            check(type == fields.get(condition.path("valueField").asText()), "比较字段类型不一致");
        } else {
            check(has(condition, "value"), "条件缺少比较值");
            if (type == FieldType.NUMBER) {
                number(condition.path("value").asText());
            }
        }
    }

    static boolean matches(JsonNode condition, Map<String, FieldType> fields, Map<String, Map<String, FieldType>> details, Map<String, ?> values) {
        if (condition.has("collection")) {
            return DetailConditions.matches(condition, details, values);
        }
        if (condition.has("rules")) {
            boolean all = "AND".equals(condition.path("logic").asText());
            for (JsonNode row : condition.path("rules")) {
                if (matches(row, fields, details, values) != all) {
                    return !all;
                }
            }
            return all;
        }
        String field = condition.path("field").asText();
        Object actual = values.get(field);
        String operator = condition.path("operator").asText();
        boolean empty = actual == null || actual.toString().isBlank();
        if ("EMPTY".equals(operator)) {
            return empty;
        }
        if ("NOT_EMPTY".equals(operator)) {
            return !empty;
        }
        Object target = has(condition, "valueField") ? values.get(condition.path("valueField").asText()) : condition.path("value").asText();
        check(!empty && target != null && !target.toString().isBlank(), "条件缺少输入：" + field);
        int compared = fields.get(field) == FieldType.NUMBER ? number(actual).compareTo(number(target)) : actual.toString().compareTo(target.toString());
        return compare(compared, operator);
    }

    static boolean compare(int compared, String operator) {
        return switch (operator) {
            case "EQ" -> compared == 0;
            case "NE" -> compared != 0;
            case "GT" -> compared > 0;
            case "GE" -> compared >= 0;
            case "LT" -> compared < 0;
            case "LE" -> compared <= 0;
            default -> throw invalid("未知条件运算符");
        };
    }
    enum Vote {
        PASS, REJECT, WAIT
    }
    /** 票数在实例锁内归并。以整数比较准确处理三分之二等比例。 */
    static Vote vote(JsonNode node, int total, int yes, int no) {
        check(total > 0 && yes >= 0 && no >= 0 && yes + no <= total, "审批席位无效");
        String mode = node.path("mode").asText("FIRST");
        if ("FIRST".equals(mode)) {
            return no > 0 ? Vote.REJECT : yes > 0 ? Vote.PASS : Vote.WAIT;
        }
        long required = switch (mode) {
            case "ALL" -> total;
            case "ANY" -> 1;
            case "RATIO" -> {
                long numerator = node.path("numerator").asInt(), denominator = node.path("denominator").asInt();
                check(node.path("numerator").isInt() && node.path("denominator").isInt() && numerator > 0 && denominator >= numerator, "通过比例无效");
                yield (total * numerator + denominator - 1) / denominator;
            }
            default -> throw invalid("审批方式无效");
        };
        return yes >= required ? Vote.PASS : total - no < required ? Vote.REJECT : Vote.WAIT;
    }
}
