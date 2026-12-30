package sm.domain.sys.base.user.service;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.user.contract.AssignmentCounts;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 用户任职关系的只读引用服务。 */
@Service
@RequiredArgsConstructor
public class UserAssignmentReferenceService implements UserAssignmentReader, OrganizationMemberReader {

    private final UserAssignmentMapper mapper;

    @Override
    public void lockForWorkflowReview() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("审核依赖锁必须参与流程安装事务");
        }
        try {
            mapper.lockForWorkflowReview();
        } catch (CannotAcquireLockException exception) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "正在维护组织、用户或任职授权，请稍后重新核对并安装", exception);
        }
    }

    @Override
    public List<Long> availableOrgIds(Long userId) {
        return mapper.availableOrgIds(userId);
    }

    @Override
    public List<Long> resolveMembers(Long orgId, Set<Long> users, Set<Long> roles, boolean leaders) {
        return resolveSeats(Set.of(orgId), users, roles, leaders).stream().map(Seat::userId).distinct().toList();
    }

    @Override
    public List<Seat> resolveSeats(Set<Long> orgIds, Set<Long> users, Set<Long> roles, boolean leaders) {
        if (orgIds.isEmpty() || users.isEmpty() && roles.isEmpty() && !leaders) {
            return List.of();
        }
        return mapper.resolveSeats(orgIds, users, roles, leaders);
    }

    @Override
    public void requireAssignment(Long userId, Long orgId) {
        if (userId == null || orgId == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "用户和组织不能为空");
        }
        long assignments = mapper.selectCount(new LambdaQueryWrapper<UserAssignmentEntity>()
                .eq(UserAssignmentEntity::getUserId, userId)
                .eq(UserAssignmentEntity::getOrgId, orgId));
        if (assignments == 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "用户未任职于所选组织");
        }
    }

    @Override
    public boolean hasEnabledPrimaryAssignments(Collection<Long> orgIds) {
        return orgIds != null && !orgIds.isEmpty() && mapper.hasEnabledPrimaryAssignments(orgIds);
    }

    @Override
    public AssignmentCounts countAssignments(Collection<Long> orgIds) {
        return mapper.countAssignments(orgIds);
    }
}
