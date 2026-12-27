package sm.domain.sys.monitor.script.service;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** 超出上限后丢弃后续字节，避免恶意或错误脚本通过输出耗尽堆内存。 */
final class BoundedOutputStream extends OutputStream {
    private final ByteArrayOutputStream delegate = new ByteArrayOutputStream();
    private final int maxBytes;
    private final int maxCharacters;
    private boolean truncated;

    BoundedOutputStream(int maxCharacters) {
        // UTF-8 每个码点最多四字节。先限制缓冲区，再按完整码点截断，避免拆开中文和补充字符。
        this.maxCharacters = maxCharacters;
        this.maxBytes = Math.multiplyExact(maxCharacters, 4);
    }

    @Override
    public void write(int value) {
        if (delegate.size() < maxBytes) {
            delegate.write(value);
        } else {
            truncated = true;
        }
    }

    @Override
    public void write(byte[] bytes, int offset, int length) {
        int remaining = maxBytes - delegate.size();
        if (remaining > 0) {
            delegate.write(bytes, offset, Math.min(remaining, length));
        }
        if (length > remaining) {
            truncated = true;
        }
    }

    String content() {
        String text = delegate.toString(StandardCharsets.UTF_8);
        if (text.codePointCount(0, text.length()) > maxCharacters) {
            truncated = true;
            text = text.substring(0, text.offsetByCodePoints(0, maxCharacters));
        }
        // strip 只移除空白，trim 还会吞掉脚本返回的首尾 NUL 等控制字符。
        return text.strip();
    }

    boolean isTruncated() {
        return truncated;
    }
}
