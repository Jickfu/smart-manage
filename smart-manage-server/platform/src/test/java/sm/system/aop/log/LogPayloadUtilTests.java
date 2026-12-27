package sm.system.aop.log;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LogPayloadUtilTests {

    @Test
    void sensitiveJsonFieldsAreMasked() {
        String payload = """
                {"username":"administrator","password":"secret","newPassword":"changed",\
                "passwordChangeTicket":"ticket-value","privateKey":"private-value","token":"abc"}""";

        String masked = LogPayloadUtil.redactJson(payload, JsonMapper.builder().build());

        assertFalse(masked.contains("secret"));
        assertFalse(masked.contains("changed"));
        assertFalse(masked.contains("ticket-value"));
        assertFalse(masked.contains("private-value"));
        assertFalse(masked.contains("\"abc\""));
        assertEquals("""
                {"username":"administrator","password":"***","newPassword":"***",\
                "passwordChangeTicket":"***","privateKey":"***","token":"***"}""", masked);
    }

    @Test
    void longPayloadIsExplicitlyTruncated() {
        assertEquals("1234...(truncated)", LogPayloadUtil.truncate("123456", 4));
    }

    @Test
    void nestedCredentialsOfAnyJsonTypeAreRedactedStructurally() {
        String payload = """
                {"items":[{"credential":{"value":"secret"}},{"token":123}],"safe":"visible"}
                """;

        String redacted = LogPayloadUtil.redactJson(payload, JsonMapper.builder().build());

        assertFalse(redacted.contains("secret"));
        assertFalse(redacted.contains("123"));
        assertEquals("{\"items\":[{\"credential\":\"***\"},{\"token\":\"***\"}],\"safe\":\"visible\"}", redacted);
    }

    @Test
    void auditCopyDropsUploadOwnershipContactAndOneTimeKeysButPreservesBusinessData() {
        String payload = """
                [{"attachmentUploadSessions":{"20":"hidden"},"uploadSessions":{"30":"hidden"},
                  "uploadSessionId":"hidden","phone":"hidden","email":"hidden","requestEncryptionKey":"hidden",
                  "responseEncryptionKey":"hidden","code":"ORG-A","amount":10000000000000000.01}]
                """;
        JsonMapper mapper = JsonMapper.builder().build();
        String copy = LogPayloadUtil.redactJson(payload, mapper);
        assertFalse(copy.contains("hidden"));
        assertEquals("ORG-A", mapper.readTree(copy).get(0).get("code").asString());
        org.junit.jupiter.api.Assertions.assertTrue(copy.contains("10000000000000000.01"));
        assertEquals("[redacted unparseable payload]", LogPayloadUtil.redactJson("uploadSessionId=hidden", mapper));
    }

    @Test
    void auditCopyOmitsJobParametersEvenIfTheEmbeddedJsonIsInvalid() {
        String payload = """
                [{"name":"example","jobData":"{\\"token\\":\\"hidden\\"}"},{"jobData":"malformed hidden"}]
                """;

        assertEquals("""
                [{"name":"example","jobData":"***"},{"jobData":"***"}]""",
                LogPayloadUtil.redactJson(payload, JsonMapper.builder().build()));
    }

    @Test
    void malformedSensitivePayloadFailsClosed() {
        assertEquals("[redacted unparseable payload]",
                LogPayloadUtil.redactJson("password=secret", JsonMapper.builder().build()));
    }
}
