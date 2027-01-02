package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;

/** 已有草稿的受控分录追加和计量调整。旧行由持锁记录恢复，不能接收调用方拼装的整单。 */
public interface BillDraftEditor {
    record Change(String objectKey, int definitionVersion, long orgId, long id, int version, String entryId,
            String quantityFieldId, Map<Long, String> quantities, List<Map<String, Object>> additions, List<String> rowKeys) {
    }

    /** 按原行 ID 和临时行键区分合入与新增，只返回本次改动的完整可读行。 */
    record Preview(BillDocument.Data head, Map<Long, BillDocument.Data> merged, Map<String, BillDocument.Data> added) {
    }

    Preview prepareAmend(Change change);

    BillDraftReceipt amend(Change change);
}
