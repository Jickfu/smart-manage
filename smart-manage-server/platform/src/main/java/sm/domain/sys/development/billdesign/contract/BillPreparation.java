package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;

/** 目标单据按业务键和输入顺序返回新增候选。跳过影响取值的写前插件时无可靠候选，head 为空并列出未覆盖的步骤。 */
public record BillPreparation(BillDocument.Data head, Map<String, List<BillDocument.Data>> entries, List<String> skipped) {
    public BillPreparation {
        entries = BillDocument.immutableLists(entries);
        skipped = List.copyOf(skipped);
        if (head == null && (skipped.isEmpty() || !entries.isEmpty())) {
            throw new IllegalArgumentException("无法准备候选时应说明原因且不返回候选分录");
        }
    }
}
