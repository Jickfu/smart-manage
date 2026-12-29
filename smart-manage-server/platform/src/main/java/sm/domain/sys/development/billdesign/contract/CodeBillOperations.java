package sm.domain.sys.development.billdesign.contract;

/**
 * 代码单据按需实现这组业务操作。提供方负责原有功能权限、数据范围、业务校验与持久化。
 * 只参与调用方的事务，不自行开启事务。仅需登记结构时使用 CodeBillProvider。
 */
public interface CodeBillOperations extends CodeBillProvider {
    BillPage query(BillQuery query);

    BillDocument read(long id);

    long createDraft(BillDraft draft);
}
