package sm.domain.sys.development.appworkspace.contract;

/** 由资源所属模块在首次保存和删除事务中维护本地目录关系，既有资源换组走工作台命令。 */
public interface WorkspaceGrouping {
    /** 仅用于明确选择分组的新增资源。调用方提供真实的应用、资源种类和刚生成的本地身份。 */
    void assign(String application, String kind, String resourceId, Long groupId);

    /** 调用方已在本事务内锁定并删除资源，未分组的资源没有对应关系。 */
    void remove(String kind, String resourceId);
}
