package sm.domain.sys.development.billdesign.contract;

/** 设计单据和代码单据在原事务内同步维护业务关联。失败时回滚整单，监听器不得自行提交或执行外部副作用。 */
public interface BillMutationListener {
    /** 仅在通过单据详情授权后，以真实主键读取生成时固定的字段。 */
    java.util.List<String> lockedFields(String objectKey, long id);

    /** 保存或提交已落库，试算不会触发。 */
    void saved(BillMutation mutation);

    /** 单头已锁定且删除校验已通过。组织取自锁定的单据，跨组织操作不能用登录组织替代。 */
    void deleting(String objectKey, long id, long orgId);
}
