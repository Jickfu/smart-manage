package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 一种单据的联查结果。仅包含当前可见的记录，编辑入口由单据提供方按照已有单据判断。 */
public record BillLookup(String name, Map<Long, Item> items, Map<String, Set<String>> readableEntryFields) {
    public BillLookup {
        items = Map.copyOf(items);
        readableEntryFields = readableEntryFields.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
    }

    /** 历史行关联必须按当前仍存在且允许读取的分录字段投影。 */
    public boolean readable(String entryId, String fieldId) {
        return fieldId != null && readableEntryFields.getOrDefault(entryId, Set.of()).contains(fieldId);
    }

    public record Item(String number, boolean editable, String billStatus, boolean awaitingApproval) {
        public Item(String number, boolean editable, String billStatus) {
            this(number, editable, billStatus, false);
        }

        public Item(String number, boolean editable) {
            this(number, editable, null);
        }
    }
}
