package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;

/** 单据在当前事务内完成写入后操作者可读的单头值及分录行 ID，不含引用对象的展示属性。 */
public record BillMutation(String objectKey, long id, Map<String, Object> values, Set<Long> rowIds, long orgId) {
    public BillMutation {
        values = BillDocument.immutableValues(values);
        rowIds = Set.copyOf(rowIds);
    }
}
