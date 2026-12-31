package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 跨单据操作的事务参与契约。调用方开启事务并负责业务日志、幂等和失败回滚。
 * 每次调用核对当前定义版本、应用和授权。普通读取持有共享锁，准备反写时直接锁定源单。
 */
public interface BillObjectGateway {
    /** 管理员预检方案包外的代码单据，不能用同名设计对象替代代码提供方。 */
    BillDescriptor describeCodeBill(String objectKey);

    /** 仅供管理员固化规则依赖，设计单据的发布版本共享锁保持至外层事务结束。 */
    BillDescriptor lockDefinition(String objectKey, int definitionVersion);

    /** 固化转换目标时，只有同应用对象可在上线前互相引用。 */
    BillDescriptor lockTargetDefinition(String sourceKey, String targetKey, int definitionVersion);

    /** 为业务执行核验 READ 或 CREATE_DRAFT 权限，并锁定指定发布版本。不能代替整单读取和写入时的授权。 */
    BillDescriptor authorizedDefinition(String objectKey, int definitionVersion, BillDescriptor.Operation operation);

    /** 追溯历史关联时按现行授权读取当前结构，业务数据仍由原单据提供方核验。 */
    BillDescriptor currentDefinition(String objectKey, BillDescriptor.Operation operation);

    BillPage query(String objectKey, int definitionVersion, BillQuery query);

    /** 单据归属和摘要必须来自同一次授权读取。归属仅供内部联查定位关系，不随查询结果返回。 */
    record Header(BillPage.Item item, long orgId) {
    }

    /** 联查和重放按详情权限读取当前摘要。设计单据不锁业务行，不能把该结果用作写入前校验。 */
    Header authorizedHeader(String objectKey, int definitionVersion, long id);

    default BillPage.Item header(String objectKey, int definitionVersion, long id) {
        return authorizedHeader(objectKey, definitionVersion, id).item();
    }

    /** 按当前身份批量联查。空集合只核验对象读取权限，供已删除目标的凭证展示。 */
    BillLookup lookup(String objectKey, Set<Long> ids);

    BillDocument read(String objectKey, int definitionVersion, long id);

    /** 设计单据直接取得单头排他锁，避免并发下推反写时从共享锁互相等待升级。代码单据仍按原提供方读取。 */
    BillDocument lockSource(String objectKey, int definitionVersion, long id);

    /** 仅允许选择目标字段可用的基础资料，业务单据实例不得作为常量保存。 */
    BillReferencePage constantPage(String objectKey, int definitionVersion, String scope, String fieldId, BillConstantQuery query);

    /** 按正式新增的权限和业务约束生成候选，不取号、不持久化、不执行写后动作。 */
    BillPreparation prepareDraft(String objectKey, int definitionVersion, BillDraft draft);

    long createDraft(String objectKey, int definitionVersion, BillDraft draft);

    /** 临时行键按分录业务键与输入行一一绑定，返回写入时分配的真实行标识。 */
    BillDraftReceipt createDraftWithReceipt(String objectKey, int definitionVersion, BillDraft draft, Map<String, List<String>> rowKeys);
}
