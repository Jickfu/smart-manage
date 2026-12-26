package sm.domain.sys.base.user.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.model.vo.ReferenceVO;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.vo.UserAssignmentVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 统一读取任职与组织路径。列表按组织范围过滤，详情、授权和回导模板保留全部任职。 */
@Component
@RequiredArgsConstructor
class UserAssignmentLoader {
    private final UserAssignmentMapper userAssignmentMapper;
    private final OrgReferenceReader orgReferenceReader;

    List<UserAssignmentVO> findByUserId(Long userId) {
        return findByUserIds(List.of(userId), null).getOrDefault(userId, List.of());
    }

    Map<Long, List<UserAssignmentVO>> findByUserIds(List<Long> userIds, List<Long> scopedOrgIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        LambdaQueryWrapper<UserAssignmentEntity> query = new LambdaQueryWrapper<UserAssignmentEntity>()
                .in(UserAssignmentEntity::getUserId, userIds)
                .in(scopedOrgIds != null, UserAssignmentEntity::getOrgId, scopedOrgIds)
                .orderByDesc(UserAssignmentEntity::getIsPrimary)
                .orderByAsc(UserAssignmentEntity::getOrgId);
        List<UserAssignmentEntity> assignments = userAssignmentMapper.selectList(query);
        Set<Long> orgIds = assignments.stream().map(UserAssignmentEntity::getOrgId).collect(Collectors.toSet());
        Map<Long, OrgReference> orgById = orgReferenceReader.findByIds(orgIds);
        Map<Long, List<UserAssignmentVO>> result = new HashMap<>();
        for (UserAssignmentEntity assignment : assignments) {
            OrgReference org = orgById.get(assignment.getOrgId());
            if (org == null) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "用户任职关联了无效组织");
            }
            UserAssignmentVO vo = new UserAssignmentVO();
            vo.setId(assignment.getId());
            vo.setOrg(new ReferenceVO(org.id(), org.number(), org.name()));
            vo.setOrgNamePath(org.namePath());
            vo.setEnabled(org.enabled());
            vo.setArchived(org.archived());
            vo.setPosition(assignment.getPosition());
            vo.setIsOrgLeader(assignment.getIsOrgLeader());
            vo.setIsPrimary(assignment.getIsPrimary());
            result.computeIfAbsent(assignment.getUserId(), ignored -> new ArrayList<>()).add(vo);
        }
        for (List<UserAssignmentVO> userAssignments : result.values()) {
            userAssignments.sort(Comparator
                    .comparing((UserAssignmentVO assignment) -> !Boolean.TRUE.equals(assignment.getIsPrimary()))
                    .thenComparing(UserAssignmentVO::getOrgNamePath));
        }
        return result;
    }
}
