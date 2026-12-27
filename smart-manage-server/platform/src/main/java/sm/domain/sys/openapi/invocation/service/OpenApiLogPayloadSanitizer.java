package sm.domain.sys.openapi.invocation.service;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 调用监控专用副本：完整解析、递归清除凭据及隐私后才允许按 UTF-8 截断。 */
final class OpenApiLogPayloadSanitizer {
    static final int MAX_BYTES = 16 * 1024;
    private static final int MAX_DEPTH = 64;
    private static final Set<String> SECRET_MARKERS = Set.of(
            "password", "passwd", "pwd", "passphrase", "otp", "verificationcode", "authcode", "sessionid",
            "token", "captcha", "ticket", "secret", "privatekey",
            "apikey", "accesskey", "encryptionkey", "signingkey", "signature", "authorization",
            "cookie", "credential", "密码", "验证码", "密钥", "私钥", "签名", "令牌");
    private static final Set<String> PRIVATE_MARKERS = Set.of(
            "idcard", "identitycard", "identitynumber", "bankcard", "bankaccount", "passport", "ssn",
            "身份证", "证件号码", "银行卡", "银行账号");

    private OpenApiLogPayloadSanitizer() {
    }

    static Snapshot sanitize(byte[] payload, JsonMapper jsonMapper) {
        if (payload == null || payload.length == 0) {
            return new Snapshot(null, false);
        }
        try {
            JsonNode root = parse(payload, jsonMapper);
            if (!root.isObject()) {
                return new Snapshot(null, false);
            }
            sanitizeNode(root, jsonMapper, 0);
            byte[] sanitized = jsonMapper.writeValueAsBytes(root);
            if (sanitized.length <= MAX_BYTES) {
                return new Snapshot(new String(sanitized, StandardCharsets.UTF_8), false);
            }
            int prefixLength = MAX_BYTES;
            // 仅在完整码点边界切分，避免把中文或补充平面字符截成非法 UTF-8。
            while (prefixLength > 0 && (sanitized[prefixLength] & 0xC0) == 0x80) {
                prefixLength--;
            }
            return new Snapshot(new String(sanitized, 0, prefixLength, StandardCharsets.UTF_8), true);
        } catch (RuntimeException exception) {
            // 解析、深度或脱敏失败只省略此方向正文，绝不回退原文或影响实际业务响应。
            return new Snapshot(null, false);
        }
    }

    private static JsonNode parse(byte[] payload, JsonMapper jsonMapper) {
        // 诊断副本也必须保留业务金额和外部标识的数值精度，不能先转 double 后再脱敏。
        return jsonMapper.readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue(payload);
    }

    private static void sanitizeNode(JsonNode node, JsonMapper jsonMapper, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("调用正文嵌套层级超过记录限制");
        }
        if (node instanceof ObjectNode objectNode) {
            for (String fieldName : Set.copyOf(objectNode.propertyNames())) {
                String normalizedName = Normalizer.normalize(fieldName, Normalizer.Form.NFKC)
                        .replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT);
                JsonNode child = objectNode.get(fieldName);
                if (normalizedName.equals("key") || normalizedName.endsWith("header") || normalizedName.endsWith("headers")
                        || SECRET_MARKERS.stream().anyMatch(normalizedName::contains)
                        || PRIVATE_MARKERS.stream().anyMatch(normalizedName::contains)) {
                    objectNode.put(fieldName, "***");
                } else if (normalizedName.contains("email") || normalizedName.contains("邮箱") || normalizedName.contains("邮件地址")
                        || normalizedName.contains("phone") || normalizedName.contains("mobile")
                        || normalizedName.contains("手机") || normalizedName.contains("电话")) {
                    // 日志中的字段值未经业务格式验证，不复用保留邮箱尾部的宽松掩码，避免其夹带凭据。
                    objectNode.put(fieldName, "***");
                } else if (child.isTextual()) {
                    objectNode.put(fieldName, sanitizeText(child.asText(), jsonMapper, depth + 1));
                } else {
                    sanitizeNode(child, jsonMapper, depth + 1);
                }
            }
        } else if (node instanceof ArrayNode arrayNode) {
            for (int index = 0; index < arrayNode.size(); index++) {
                JsonNode child = arrayNode.get(index);
                if (child.isTextual()) {
                    arrayNode.set(index, jsonMapper.getNodeFactory().textNode(sanitizeText(child.asText(), jsonMapper, depth + 1)));
                } else {
                    sanitizeNode(child, jsonMapper, depth + 1);
                }
            }
        }
    }

    private static String sanitizeText(String text, JsonMapper jsonMapper, int depth) {
        if (depth > MAX_DEPTH) {
            return "***";
        }
        String stripped = text.stripLeading();
        if (stripped.startsWith("\uFEFF")) {
            stripped = stripped.substring(1).stripLeading();
        }
        if (!stripped.startsWith("{") && !stripped.startsWith("[") && !stripped.startsWith("\"")) {
            return text;
        }
        // 某些业务字段携带字符串化 JSON，同样清除嵌套凭据，畸形内容不原样保留。
        try {
            JsonNode nested = parse(stripped.getBytes(StandardCharsets.UTF_8), jsonMapper);
            if (nested.isTextual()) {
                // 多次 JSON 字符串化不能成为旁路；每次解包都计入同一个深度预算，并保留原字符串层级。
                return jsonMapper.writeValueAsString(sanitizeText(nested.asText(), jsonMapper, depth + 1));
            }
            sanitizeNode(nested, jsonMapper, depth);
            return jsonMapper.writeValueAsString(nested);
        } catch (RuntimeException exception) {
            return "***";
        }
    }

    record Snapshot(String body, boolean truncated) {
    }
}
