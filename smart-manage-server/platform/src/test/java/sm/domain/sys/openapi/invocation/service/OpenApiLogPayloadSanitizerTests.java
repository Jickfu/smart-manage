package sm.domain.sys.openapi.invocation.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证调用正文仅保留脱敏副本，失败路径不回退原文。 */
class OpenApiLogPayloadSanitizerTests {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void redactsCredentialsRecursivelyWithoutRemovingBusinessKeys() {
        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize("""
                {"categoryKey":"visible-category","keyId":"visible-key-id",
                 "items":[{"password":{"value":"synthetic-nested-value"}},
                          {"token":739123},{"safe":[{"private_key":"synthetic-private-value"}]}]}
                """);

        JsonNode body = JSON.readTree(snapshot.body());
        assertThat(body.get("categoryKey").asText()).isEqualTo("visible-category");
        assertThat(body.get("keyId").asText()).isEqualTo("visible-key-id");
        assertThat(body.at("/items/0/password").asText()).isEqualTo("***");
        assertThat(body.at("/items/1/token").asText()).isEqualTo("***");
        assertThat(body.at("/items/2/safe/0/private_key").asText()).isEqualTo("***");
        assertThat(snapshot.body()).doesNotContain("synthetic-nested-value", "739123", "synthetic-private-value");
        assertThat(snapshot.truncated()).isFalse();
    }

    @Test
    void normalizesCredentialNamesIncludingSeparatorsAndFullWidthCharacters() {
        List<String> fieldNames = List.of("private_key", "api-key", "Request_Encryption_Key",
                "Signature", "Cookie", "Set-Cookie", "SM-CSRF-Token", "passphrase", "OTP",
                "verification-code", "auth_code", "session_id", "私钥", "ｐａｓｓｗｏｒｄ");
        ObjectNode source = JSON.createObjectNode();
        for (String fieldName : fieldNames) {
            source.put(fieldName, "synthetic-hidden-value");
        }

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(JSON.writeValueAsString(source));
        JsonNode body = JSON.readTree(snapshot.body());

        for (String fieldName : fieldNames) {
            assertThat(body.get(fieldName).asText()).as(fieldName).isEqualTo("***");
        }
        assertThat(snapshot.body()).doesNotContain("synthetic-hidden-value");
    }

    @Test
    void removesHeadersContainersRegardlessOfTheirValueShape() {
        String source = JSON.writeValueAsString(Map.of(
                "request_headers", List.of(Map.of("name", "Authorization", "value", "synthetic-bearer")),
                "responseHeader", "Set-Cookie: synthetic-session",
                "nested", Map.of("headers", Map.of("X-Api-Key", "synthetic-header-key"))));

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);
        JsonNode body = JSON.readTree(snapshot.body());

        assertThat(body.get("request_headers").asText()).isEqualTo("***");
        assertThat(body.get("responseHeader").asText()).isEqualTo("***");
        assertThat(body.at("/nested/headers").asText()).isEqualTo("***");
        assertThat(snapshot.body()).doesNotContain("synthetic-bearer", "synthetic-session", "synthetic-header-key");
    }

    @Test
    void redactsStringifiedJsonInsideObjectsAndArrays() {
        String inner = JSON.writeValueAsString(Map.of("password", "synthetic-inner-secret", "safe", "retained"));
        String nested = JSON.writeValueAsString(Map.of("nested", inner));
        String source = JSON.writeValueAsString(Map.of("payload", nested, "rows", List.of(inner), "bomPayload", "\uFEFF" + inner));

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);
        JsonNode body = JSON.readTree(snapshot.body());
        JsonNode sanitizedNested = JSON.readTree(body.get("payload").asText());
        JsonNode sanitizedInner = JSON.readTree(sanitizedNested.get("nested").asText());
        JsonNode sanitizedArrayItem = JSON.readTree(body.get("rows").get(0).asText());

        assertThat(sanitizedInner.get("password").asText()).isEqualTo("***");
        assertThat(sanitizedInner.get("safe").asText()).isEqualTo("retained");
        assertThat(sanitizedArrayItem.get("password").asText()).isEqualTo("***");
        assertThat(JSON.readTree(body.get("bomPayload").asText()).get("password").asText()).isEqualTo("***");
        assertThat(snapshot.body()).doesNotContain("synthetic-inner-secret");
    }

    @Test
    void redactsRepeatedlyStringifiedJsonAndKeepsItsStringLayers() {
        String encoded = "{\"password\":\"synthetic-multiple-secret\",\"safe\":\"retained\"}";
        for (int layer = 0; layer < 4; layer++) {
            encoded = JSON.writeValueAsString(encoded);
        }

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(JSON.writeValueAsString(Map.of("payload", encoded)));
        String decoded = JSON.readTree(snapshot.body()).get("payload").asText();
        for (int layer = 0; layer < 4; layer++) {
            decoded = JSON.readTree(decoded).asText();
        }

        assertThat(JSON.readTree(decoded).get("password").asText()).isEqualTo("***");
        assertThat(JSON.readTree(decoded).get("safe").asText()).isEqualTo("retained");
        assertThat(snapshot.body()).doesNotContain("synthetic-multiple-secret");
    }

    @Test
    void stringDecodingSharesObjectDepthBudget() {
        String encoded = "{\"password\":\"synthetic-depth-secret\"}";
        for (int layer = 0; layer < 6; layer++) {
            encoded = JSON.writeValueAsString(encoded);
        }
        ObjectNode root = JSON.createObjectNode();
        ObjectNode leaf = root;
        for (int level = 0; level < 60; level++) {
            ObjectNode nested = JSON.createObjectNode();
            leaf.set("nested", nested);
            leaf = nested;
        }
        leaf.put("payload", encoded);

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(JSON.writeValueAsString(root));

        assertThat(snapshot.body()).isNotNull().doesNotContain("synthetic-depth-secret");
        assertThat(snapshot.truncated()).isFalse();
    }

    @Test
    void preservesExactBusinessNumbersIncludingStringifiedJson() {
        String numbers = "{\"amount\":1.2345678901234567890123456789,\"externalId\":9007199254740993,\"hugeId\":1234567890123456789012345678901234567890,\"exponent\":1.2300e+25}";
        ObjectNode source = JSON.createObjectNode();
        source.set("data", JSON.readerFor(JsonNode.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(numbers));
        source.put("encoded", numbers);

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(JSON.writeValueAsString(source));
        JsonNode body = JSON.readerFor(JsonNode.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(snapshot.body());
        JsonNode nested = JSON.readerFor(JsonNode.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(body.get("encoded").asText());

        for (JsonNode data : List.of(body.get("data"), nested)) {
            assertThat(new BigDecimal(data.get("amount").asText())).isEqualByComparingTo("1.2345678901234567890123456789");
            assertThat(data.get("externalId").asText()).isEqualTo("9007199254740993");
            assertThat(data.get("hugeId").asText()).isEqualTo("1234567890123456789012345678901234567890");
            assertThat(new BigDecimal(data.get("exponent").asText())).isEqualByComparingTo("1.2300e+25");
        }
    }

    @Test
    void masksContactInformationAndRemovesIdentityAndBankValues() {
        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize("""
                {"data":{"phone":"13812345678","emailAddress":"synthetic@example.invalid",
                         "identity_card":"synthetic-identity","bank_account":"synthetic-bank",
                         "mobileNumber":["13812345678"],"联系人电话":"13812345678"}}
                """);
        JsonNode data = JSON.readTree(snapshot.body()).get("data");

        assertThat(data.get("phone").asText()).isEqualTo("***");
        assertThat(data.get("emailAddress").asText()).isEqualTo("***");
        assertThat(data.get("identity_card").asText()).isEqualTo("***");
        assertThat(data.get("bank_account").asText()).isEqualTo("***");
        assertThat(data.get("mobileNumber").asText()).isEqualTo("***");
        assertThat(data.get("联系人电话").asText()).isEqualTo("***");
        assertThat(snapshot.body()).doesNotContain("13812345678", "synthetic@example.invalid",
                "synthetic-identity", "synthetic-bank");
    }

    @Test
    void removesUnvalidatedContactValuesContainingStringifiedCredentials() {
        // 固定字段顺序，使凭据位于 @ 之后，覆盖保留邮箱域名的宽松掩码曾遗漏的分支。
        String embedded = "{\"address\":\"a@example.invalid\",\"password\":\"synthetic-email-secret\"}";
        String source = JSON.writeValueAsString(Map.of("email", embedded, "phone", embedded));

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);
        JsonNode body = JSON.readTree(snapshot.body());

        assertThat(body.get("email").asText()).isEqualTo("***");
        assertThat(body.get("phone").asText()).isEqualTo("***");
        assertThat(snapshot.body()).doesNotContain("synthetic-email-secret", "example.invalid");
    }

    @Test
    void neverRetainsMalformedOrMultipleRootPayloads() {
        for (String source : List.of("{\"safe\":\"synthetic-malformed", "synthetic-raw-text",
                "{} {\"password\":\"synthetic-trailing\"}")) {
            OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);
            assertThat(snapshot.body()).as(source).isNull();
            assertThat(snapshot.truncated()).isFalse();
        }
    }

    @Test
    void replacesMalformedStringifiedJsonInsteadOfKeepingItsRawText() {
        String source = JSON.writeValueAsString(Map.of(
                "broken", "{\"unrecognized\":\"synthetic-broken",
                "multiple", "{} {\"unrecognized\":\"synthetic-trailing\"}"));

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);
        JsonNode body = JSON.readTree(snapshot.body());

        assertThat(body.get("broken").asText()).isEqualTo("***");
        assertThat(body.get("multiple").asText()).isEqualTo("***");
        assertThat(snapshot.body()).doesNotContain("synthetic-broken", "synthetic-trailing");
    }

    @Test
    void appliesLimitAfterRedactingLargeCredentials() {
        String source = JSON.writeValueAsString(Map.of(
                "password", "synthetic-secret-".repeat(OpenApiLogPayloadSanitizer.MAX_BYTES),
                "safe", "visible-after-redaction"));

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);
        JsonNode body = JSON.readTree(snapshot.body());

        assertThat(snapshot.truncated()).isFalse();
        assertThat(body.get("password").asText()).isEqualTo("***");
        assertThat(body.get("safe").asText()).isEqualTo("visible-after-redaction");
        assertThat(snapshot.body().getBytes(StandardCharsets.UTF_8)).hasSizeLessThan(OpenApiLogPayloadSanitizer.MAX_BYTES);
    }

    @Test
    void truncatesUtf8OnlyBetweenCompleteUnicodeCodePoints() {
        String source = JSON.writeValueAsString(Map.of("note", "😀".repeat(OpenApiLogPayloadSanitizer.MAX_BYTES)));

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(source);

        assertThat(snapshot.truncated()).isTrue();
        assertThat(snapshot.body()).startsWith("{\"note\":\"").endsWith("😀").doesNotContain("\uFFFD");
        assertThat(snapshot.body().getBytes(StandardCharsets.UTF_8).length)
                .isLessThanOrEqualTo(OpenApiLogPayloadSanitizer.MAX_BYTES)
                .isGreaterThan(OpenApiLogPayloadSanitizer.MAX_BYTES - 4);
    }

    @Test
    void omitsEmptyOrExcessivelyNestedPayloads() {
        assertThat(OpenApiLogPayloadSanitizer.sanitize(null, JSON).body()).isNull();
        assertThat(OpenApiLogPayloadSanitizer.sanitize(new byte[0], JSON).body()).isNull();
        String deeplyNested = "{\"value\":".repeat(70) + "\"synthetic-deep\"" + "}".repeat(70);

        OpenApiLogPayloadSanitizer.Snapshot snapshot = sanitize(deeplyNested);

        assertThat(snapshot.body()).isNull();
        assertThat(snapshot.truncated()).isFalse();
    }

    private OpenApiLogPayloadSanitizer.Snapshot sanitize(String source) {
        return OpenApiLogPayloadSanitizer.sanitize(source.getBytes(StandardCharsets.UTF_8), JSON);
    }
}
