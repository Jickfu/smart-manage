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

    boolean canList();

    boolean canInspect();

    Page page(Query query);

    void lock(String application, String id);

    Usage usage(String application, String id);

    List<Design> related(String application, String objectKey, String service, Set<String> codes);
}
