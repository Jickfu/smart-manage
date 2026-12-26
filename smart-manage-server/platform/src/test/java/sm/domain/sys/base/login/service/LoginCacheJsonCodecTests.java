package sm.domain.sys.base.login.service;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.login.model.TemporaryLoginGrant;
import sm.infrastructure.json.JsonConfig;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LoginCacheJsonCodecTests {
    private final LoginCacheJsonCodec codec = new LoginCacheJsonCodec(jsonMapper());

    @Test
    void temporaryLoginGrantRoundTripDoesNotWriteJavaTypeMetadata() {
        TemporaryLoginGrant grant = new TemporaryLoginGrant(
                "grant-id", 1L, 9L, "target", 3L, "排障", LocalDateTime.of(2026, 8, 26, 20, 0));

        String json = codec.write(grant);
        TemporaryLoginGrant restored = codec.read(json, TemporaryLoginGrant.class);

        assertFalse(json.contains("@class"));
        assertFalse(json.contains(TemporaryLoginGrant.class.getName()));
        assertEquals(grant, restored);
    }

    @Test
    void captchaChallengeRoundTripUsesOnlyTheTypedServerState() {
        var challenge = new SliderCaptchaStore.Answer(164, "account-digest");

        String json = codec.write(challenge);
        var restored = codec.read(json, SliderCaptchaStore.Answer.class);

        assertEquals(challenge, restored);
        assertFalse(json.contains("@class"));
    }

    @Test
    void javaTypeMetadataIsRejectedInsteadOfInstantiatingDeclaredClass() {
        String maliciousJson = """
                {"@class":"java.util.HashMap","grantId":"grant-id","issuerUserId":"1",\
                "targetUserId":"9","targetUsername":"target","reason":"排障",\
                "expiresAt":"2026-08-26 20:00:00"}
                """;

        assertThrows(BizException.class,
                () -> codec.read(maliciousJson, TemporaryLoginGrant.class));
    }

    private JsonMapper jsonMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new JsonConfig().customizer().customize(builder);
        return builder.build();
    }
}
