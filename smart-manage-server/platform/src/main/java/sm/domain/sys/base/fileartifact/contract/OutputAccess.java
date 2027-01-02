package sm.domain.sys.base.fileartifact.contract;

/** 领取输出制品前复核当前业务权限和完整快照。文件所有者及有效期由文件中心统一核验。 */
public interface OutputAccess {
    void authorize(long artifactId);

    /** 进入待删除后清除查询条件和选中单据。物理文件清理可能重试，必须幂等。 */
    void discard(long artifactId);
}
