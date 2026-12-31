package sm.domain.sys.development.billdesign.contract;

import java.math.BigDecimal;
import java.util.Map;

/** 参与目标单据的可写事务。调用方负责锁定关联、计算本次贡献差额并维护幂等记录。 */
public interface BillWriteback {
    /** 预选、执行和回执重放按当前来源单据核验读取与保存范围，不要求源单仍是草稿。 */
    void requireAccess(String objectKey, int definitionVersion, long id);

    /** 按当前发布定义的单头字段稳定标识累加差额。只允许反写合格的只读数值字段，保持单据状态不变。 */
    void accumulate(String objectKey, long id, Map<String, BigDecimal> deltas);
}
