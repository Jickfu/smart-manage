package sm.system.storage;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 文件内容摘要与日志使用的短对象键摘要。 */
public final class StorageDigestUtil {
    private StorageDigestUtil() {
    }

    public static String objectKeyHash(String objectKey) {
        byte[] digest = newSha256().digest(objectKey.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest, 0, 8);
    }

    public static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("运行环境不支持 SHA-256", exception);
        }
    }
}
