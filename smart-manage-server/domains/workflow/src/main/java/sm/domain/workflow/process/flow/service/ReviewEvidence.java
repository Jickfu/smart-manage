package sm.domain.workflow.process.flow.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 摘要绑定本轮审核实际读取的目标身份、任职和现场修订，不在响应里传递整份任职表。调用方按稳定顺序写入。 */
final class ReviewEvidence {
    private final MessageDigest digest;

    ReviewEvidence() {
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    void add(String type, Object... fields) {
        digest.update(type.getBytes(StandardCharsets.UTF_8));
        digest.update(FlowRules.write(fields).getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    // 草稿和发布图各自可能接近单份 JSON 的长度上限，不能再把二者拼成一份大 JSON。
    void addModel(String model) {
        digest.update(model.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    String finish() {
        return HexFormat.of().formatHex(digest.digest());
    }
}
