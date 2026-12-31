package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;

/** 主从代码单据显式支持按分录、临时行键返回落库行 ID，顺序变化或内容相同均不得混淆。 */
public interface CodeBillRowReceipt extends CodeBillPreparation {
    BillDraftReceipt createDraftWithReceipt(BillDraft draft, Map<String, List<String>> rowKeys);
}
