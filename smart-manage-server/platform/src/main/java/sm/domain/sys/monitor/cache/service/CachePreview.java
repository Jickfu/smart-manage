package sm.domain.sys.monitor.cache.service;

import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.monitor.cache.model.vo.CacheValueItemVO;
import sm.domain.sys.monitor.cache.model.vo.CacheValueVO;

/** 同一次预览的名称和正文共享字节额度，不能为每个集合成员分别放行 64 KiB。 */
final class CachePreview {
    static final int MAX_ITEMS = 100;
    static final int MAX_BYTES = 64 * 1024;

    private final List<CacheValueItemVO> items = new ArrayList<>();
    private int remaining = MAX_BYTES;
    private boolean truncated;

    int size() {
        return items.size();
    }

    boolean full() {
        return truncated || remaining == 0 || items.size() == MAX_ITEMS;
    }

    void markTruncated() {
        truncated = true;
    }

    void addJson(JsonMapper mapper, Object value) {
        // 单个系统参数也可能很长。保留最多 MAX_BYTES + 1 个字符即可判断是否溢出，
        // 再由 fit 按实际 UTF-8 字节数截断，避免为整个 JSON 创建大字符串。
        StringBuilder buffer = new StringBuilder();
        mapper.writeValue(new Writer() {
            @Override
            public void write(char[] chars, int offset, int length) {
                buffer.append(chars, offset, Math.min(length, MAX_BYTES + 1 - buffer.length()));
            }

            @Override
            public void write(String text, int offset, int length) {
                buffer.append(text, offset, offset + Math.min(length, MAX_BYTES + 1 - buffer.length()));
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        }, value);
        add(null, buffer.toString(), null, false);
    }

    void add(String name, String value, Double score, boolean base64) {
        if (full()) {
            truncated = true;
            return;
        }
        String label = fit(name);
        // Base64 只能在完整的四字符组之间截断，保证剩余内容仍可解码。
        if (base64 && value != null && value.length() > remaining) {
            value = value.substring(0, remaining / 4 * 4);
            truncated = true;
        }
        items.add(CacheValueItemVO.builder().name(label).value(fit(value)).score(score).base64(base64).build());
    }

    CacheValueVO result(String key, String type, boolean hasMore) {
        return CacheValueVO.builder().key(key).type(type).truncated(truncated || hasMore).items(items).build();
    }

    private String fit(String text) {
        if (text == null) {
            return null;
        }
        // 按 Unicode 码点计算 UTF-8 字节数，不能从代理对中间截断。
        for (int index = 0; index < text.length();) {
            int codePoint = text.codePointAt(index);
            int bytes = codePoint <= 0x7F ? 1 : codePoint <= 0x7FF ? 2 : codePoint <= 0xFFFF ? 3 : 4;
            if (bytes > remaining) {
                truncated = true;
                return text.substring(0, index);
            }
            remaining -= bytes;
            index += Character.charCount(codePoint);
        }
        return text;
    }
}
