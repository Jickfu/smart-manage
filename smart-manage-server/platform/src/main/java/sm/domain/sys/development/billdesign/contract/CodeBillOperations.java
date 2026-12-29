package sm.domain.sys.development.billdesign.contract;

import java.util.Map;
import java.util.Set;

/**
 * 代码单据按需实现这组业务操作。提供方负责原有功能权限、数据范围、业务校验与持久化。
 * 只参与调用方的事务，不自行开启事务。仅需登记结构时使用 CodeBillProvider。
 */
public interface CodeBillOperations extends CodeBillProvider {
    /** 读取运行时结构前复核原单据 READ 或 CREATE_DRAFT 的功能权限，不授予任何单据数据的访问权。 */
    void requireAccess(BillDescriptor.Operation operation);

    BillPage query(BillQuery query);

    BillDocument read(long id);

    /** 联查非空 ID 集合。按详情权限和数据范围过滤，不能以新建权代替对已有单据的编辑权。 */
    Map<Long, BillLookup.Item> lookup(Set<Long> ids);

    long createDraft(BillDraft draft);
}
