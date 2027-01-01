package sm.domain.sys.development.appworkspace.contract;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 工作流装配时提供应用维度的设计摘要。草稿正文、人员和脚本均由流程领域保管。 */
public interface WorkspaceFlows {
    record Design(String id, String code, String name, String business, int publishedVersion, LocalDateTime updateTime) {
    }

    record Query(String application, String keyword, String id, Set<String> memberIds, boolean excludeMembers, long offset, int limit) {
    }

    record Page(long total, List<Design> records) {
    }

    /** 只返回流程实际绑定的业务对象和显式服务标识。 */
    record Usage(String objectKey, List<String> services) {
    }

    /** 工作台的版本投影只携带结构与显式服务引用，不含办理人、入参值和脚本正文。 */
    record Node(String id, String name, String type, String service, String serviceRevision) {
    }

    /** businessRevision 是流程发布时冻结的适用单据版本，草稿和无版本的提供方留空。 */
    record Snapshot(String id, String code, String name, String objectKey, String businessRevision, int version, List<Node> nodes) {
    }

    /** 未指定版本则按应用批量读取草稿或最新发布，指定版本时必须同时提供所属流程 ID。 */
    List<Snapshot> snapshots(Set<String> applications, boolean draft, String id, Integer version);

    /** 有审批方案查看权限时，补充仍被启用方案使用的历史版本，不含组织或匹配条件。 */
    List<Snapshot> earlierApprovals(Set<String> applications);

    List<Integer> versions(String application, String id);

    boolean canList();

    boolean canInspect();

    /** 适用方案由流程管理单独授权，查看流程设计不代表能查看方案。 */
    boolean canInspectApprovals();

    Page page(Query query);

    void lock(String application, String id);

    Usage usage(String application, String id);

    List<Design> related(String application, String objectKey, String service, Set<String> codes);
}
