package sm.domain.sys.development.billprint.contract;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 只允许纯文本和明确绑定的单头、分录、子表列，不接收 SQL、脚本、外链或任意文件路径。纸张边距使用毫米，字号与行高使用磅。 */
public record PrintTemplate(String key, String name, String sourceKey, int sourceVersion, String purpose, boolean enabled, boolean preferred,
        String paper, boolean landscape, int margin, int fontSize, int rowHeight, String title, String footer, String watermark,
        boolean repeatHeader, boolean pagePerBill, boolean pagePerGroup, boolean hideEmpty, boolean subtotal,
        List<String> head, String entryId, List<String> columns, String childId, List<String> children,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Integer> widths,
        @JsonInclude(JsonInclude.Include.NON_NULL) String barcodeField,
        @JsonInclude(JsonInclude.Include.NON_NULL) String qrField,
        @JsonInclude(JsonInclude.Include.NON_NULL) String logoPng) {

    public PrintTemplate(String key, String name, String sourceKey, int sourceVersion, String purpose, boolean enabled, boolean preferred,
            String paper, boolean landscape, int margin, int fontSize, int rowHeight, String title, String footer, String watermark,
            boolean repeatHeader, boolean pagePerBill, boolean pagePerGroup, boolean hideEmpty, boolean subtotal,
            List<String> head, String entryId, List<String> columns, String childId, List<String> children, Map<String, Integer> widths) {
        this(key, name, sourceKey, sourceVersion, purpose, enabled, preferred, paper, landscape, margin, fontSize, rowHeight, title, footer, watermark,
                repeatHeader, pagePerBill, pagePerGroup, hideEmpty, subtotal, head, entryId, columns, childId, children, widths, null, null, null);
    }

    public PrintTemplate {
        widths = widths == null ? Map.of() : widths;
    }

    public boolean report() {
        return "REPORT".equals(purpose);
    }

    public PrintTemplate bind(String targetKey, String source, int version) {
        return new PrintTemplate(targetKey, name, source, version, purpose, enabled, preferred, paper, landscape, margin, fontSize, rowHeight, title, footer, watermark, repeatHeader, pagePerBill, pagePerGroup, hideEmpty, subtotal, head, entryId, columns, childId, children, widths, barcodeField, qrField, logoPng);
    }
}
