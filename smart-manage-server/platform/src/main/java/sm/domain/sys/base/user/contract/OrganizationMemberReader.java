package sm.domain.sys.base.user.contract;

import java.util.List;
import java.util.Set;

/** 读取在指定组织有效任职的人员，按指定人员、显式角色和负责人取并集。 */
public interface OrganizationMemberReader {
    /** 仅在流程安装短事务内稳定任职和组织范围，避免审核复算后增删关系。 */
    void lockForWorkflowReview();

    /** 列表和汇总需在分页前按用户仍有有效任职的组织过滤。 */
    List<Long> availableOrgIds(Long userId);

    List<Long> resolveMembers(Long orgId, Set<Long> users, Set<Long> roles, boolean leaders);

    /** 批量核对多组织下的任职。roleId 只返回所查角色的显式授权，为空表示人员或负责人命中。 */
    record Seat(Long orgId, Long userId, Long roleId, boolean leader, Long assignmentId, Long membershipId) {
    }

    List<Seat> resolveSeats(Set<Long> orgIds, Set<Long> users, Set<Long> roles, boolean leaders);
}
