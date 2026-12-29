package sm.domain.sys.development.billdesign.contract;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 只允许新增暂存单。单据和行 ID、编号、身份、状态均由目标业务模块生成。 */
public record BillDraft(long expectedOrgId, LocalDate bizDate, Map<String, Object> values, Map<String, List<Map<String, Object>>> entries) {
    public BillDraft {
        values = BillDocument.immutableValues(values);
        entries = entries.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                section -> section.getValue().stream().map(BillDocument::immutableValues).toList()));
    }
}
