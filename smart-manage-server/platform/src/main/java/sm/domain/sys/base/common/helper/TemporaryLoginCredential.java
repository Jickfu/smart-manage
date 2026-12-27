package sm.domain.sys.base.common.helper;

import java.security.SecureRandom;
import java.util.Base64;

/** 代登录签发、登录分流与新密码校验共用同一凭证格式。 */
public final class TemporaryLoginCredential {
    private static final String PREFIX = "SMTL1.";
    private static final int RANDOM_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final int ENCODED_LENGTH = ENCODER.encodeToString(new byte[RANDOM_BYTES]).length();

    private TemporaryLoginCredential() {
    }

    public static String create() {
        byte[] randomBytes = new byte[RANDOM_BYTES];
        SECURE_RANDOM.nextBytes(randomBytes);
        return PREFIX + ENCODER.encodeToString(randomBytes);
    }

    public static boolean matches(String value) {
        if (value == null || value.length() != PREFIX.length() + ENCODED_LENGTH || !value.startsWith(PREFIX)) {
            return false;
        }
        // 只保留签发器能生成的无填充 Base64URL 文本，避免把仅前缀相同的普通密码当成代登录凭证。
        String payload = value.substring(PREFIX.length());
        try {
            return payload.equals(ENCODER.encodeToString(Base64.getUrlDecoder().decode(payload)));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
