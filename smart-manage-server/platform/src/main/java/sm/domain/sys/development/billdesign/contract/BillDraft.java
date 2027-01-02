package sm.domain.sys.development.billdesign.contract;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 只允许新增暂存单。单据和行 ID、编号、身份、状态均由目标业务模块生成。 */
public record BillDraft(long expectedOrgId, LocalDate bizDate, Map<String, Object> values, Map<String, List<Map<String, Object>>> entries,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, List<RowLink>> rowLinks) {
    /** 文件内的临时行键只建立新行之间的归属，不能指定持久化 ID。 */
    public record RowLink(String clientKey, String parentRowKey) {
    }

    public BillDraft(long expectedOrgId, LocalDate bizDate, Map<String, Object> values, Map<String, List<Map<String, Object>>> entries) {
        this(expectedOrgId, bizDate, values, entries, Map.of());
    }

    public BillDraft {
        rowLinks = rowLinks == null ? Map.of() : BillDocument.immutableLists(rowLinks);
        values = BillDocument.immutableValues(values);
        entries = entries.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                section -> section.getValue().stream().map(BillDocument::immutableValues).toList()));
    }
}
