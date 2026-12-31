package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 暂存单创建回执。按分录业务键、临时行键找到持久化行 ID，不依赖回读顺序或业务字段去重。 */
public record BillDraftReceipt(long id, Map<String, Map<String, Long>> rowIds, List<String> lockedFields) {
    public BillDraftReceipt(long id, Map<String, Map<String, Long>> rowIds) {
        this(id, rowIds, List.of());
    }

    public BillDraftReceipt {
        lockedFields = List.copyOf(lockedFields);
        rowIds = rowIds.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
    }
}
