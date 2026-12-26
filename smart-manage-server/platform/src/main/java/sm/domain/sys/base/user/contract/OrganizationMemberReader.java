package sm.domain.sys.base.user.contract;

import java.util.List;
import java.util.Set;

/** 读取在指定组织有效任职的人员，按指定人员、显式角色和负责人取并集。 */
public interface OrganizationMemberReader {
    /** 列表和汇总需在分页前按用户仍有有效任职的组织过滤。 */
    List<Long> availableOrgIds(Long userId);

    List<Long> resolveMembers(Long orgId, Set<Long> users, Set<Long> roles, boolean leaders);
}
