package sm.system.workflow;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 业务单据声明可用能力，按本领域授权读取引用。写操作参与调用方事务，不得自行开启或提交事务。 */
public interface WorkflowBusiness {
    String key();

    /** 显式关联功能目录；业务 key 不承担领域或应用归属解析职责。 */
    String featureKey();

    String name();

    /** 按单据的当前完整编号精确查找。编号可跨组织重复，先按原单详情权限和数据范围过滤，再按 ID 升序取最多 limit 条。 */
    default List<Long> findVisibleIdsByNumber(String number, int limit) {
        return List.of();
    }

    /** 批量读取当前可查看单据的最新编号。缺失或无权访问的单据不返回，审批参与资格不能替代原单授权。 */
    default Map<Long, String> visibleNumbers(Collection<Long> ids) {
        return Map.of();
    }

    Map<String, FieldType> conditionFields();

    /** 业务字段的显示名，条件以稳定字段标识保存。 */
    default Map<String, String> conditionLabels() {
        return Map.of();
    }

    /** 可按同行条件判断的明细集合。数字列必须由业务方先统一单位。 */
    default Map<String, Map<String, FieldType>> detailFields() {
        return Map.of();
    }

    /** 明细集合名和“集合.字段”对应的显示名称。 */
    default Map<String, String> detailLabels() {
        return Map.of();
    }

    /** 审批前锁定业务主单，并校验仍绑定指定流程轮次。锁顺序固定为主单、实例。 */
    void lock(Long businessId, Long instanceId);

    /** 当前轮次结束时回写业务状态，失败必须使引擎推进一同回滚。 */
    void completed(Long businessId, Long instanceId, Outcome outcome);

    /** 有且仅有业务声明的动作才可作为审批成功的必要条件。 */
    default String requiredAction() {
        return null;
    }

    /** 由结果交付事务调用，提供方核准来源及状态后生成并返回业务回执。 */
    default String executeAction(Long businessId, Long instanceId, String action, Long triggerId) {
        throw new IllegalStateException("该单据没有授权流程动作");
    }
    enum Outcome {
        APPROVED, REJECTED, WITHDRAWN, TERMINATED
    }

    enum FieldType {
        NUMBER, TEXT
    }
}
