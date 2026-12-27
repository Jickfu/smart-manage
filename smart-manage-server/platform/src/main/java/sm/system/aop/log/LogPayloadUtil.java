package sm.system.aop.log;

import java.util.Locale;
import java.util.Set;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 操作日志正文截断与敏感字段脱敏工具。 */
public final class LogPayloadUtil {
    private static final int DEFAULT_MAX = 4000;
    private static final Set<String> SENSITIVE_MARKERS = Set.of(
            "password", "captcha", "token", "authorization", "secret", "privatekey", "accesskey",
            "ticket", "credential", "encryptionkey", "uploadsession", "verificationcode");

    private LogPayloadUtil() {
    }

    public static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        int limit = max > 0 ? max : DEFAULT_MAX;
        return value.length() <= limit ? value : value.substring(0, limit) + "...(truncated)";
    }

    /**
     * 解析 JSON 树后递归清除凭据字段，覆盖嵌套对象、数组以及非字符串值。
     * 操作日志输入来自已序列化的参数，解析失败时省略正文，禁止回退到原文。
     */
    public static String redactJson(String json, JsonMapper jsonMapper) {
        if (json == null || json.isEmpty()) {
            return json;
        }
        try {
            JsonNode root = jsonMapper.readerFor(JsonNode.class)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .readValue(json);
            redactNode(root);
            return jsonMapper.writeValueAsString(root);
        } catch (JacksonException exception) {
            return "[redacted unparseable payload]";
        }
    }

    private static void redactNode(JsonNode node) {
        if (node instanceof ObjectNode objectNode) {
            for (String propertyName : Set.copyOf(objectNode.propertyNames())) {
                JsonNode child = objectNode.get(propertyName);
                if (isSensitiveName(propertyName)) {
                    objectNode.put(propertyName, "***");
                } else {
                    redactNode(child);
                }
            }
            return;
        }
        if (node instanceof ArrayNode arrayNode) {
            for (JsonNode child : arrayNode) {
                redactNode(child);
            }
        }
    }

    private static boolean isSensitiveName(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        // 普通操作日志权限不代表可以查看用户联系方式，业务编码 code 则需保留供审计。
        // 定时任务参数是字符串形式的 JSON，可能尚未通过校验，整段省略以免泄露内嵌凭据。
        return normalized.equals("email") || normalized.equals("phone") || normalized.equals("jobdata")
                || SENSITIVE_MARKERS.stream().anyMatch(normalized::contains);
    }
}
