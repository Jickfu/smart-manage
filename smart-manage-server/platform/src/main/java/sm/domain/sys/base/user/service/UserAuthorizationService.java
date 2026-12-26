package sm.domain.sys.base.user.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.permission.service.PermissionService;
import sm.domain.sys.base.role.service.RoleService;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.UserRoleAssignmentSaveForm;
import sm.domain.sys.base.user.model.vo.UserAssignedRoleVO;
import sm.domain.sys.base.user.model.vo.UserAssignmentVO;
import sm.domain.sys.base.user.model.vo.UserRoleAssignmentWorkspaceVO;
import sm.domain.sys.base.user.model.vo.UserRoleOrganizationVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 用户角色分配与当前授权查询服务。 */
@Service
@RequiredArgsConstructor
public class UserAuthorizationService {
    private final UserMapper userMapper;
    private final RoleService roleService;
    private final UserAssignmentLoader assignmentLoader;
    private final UserTxService txService;
    private final PermissionService permissionService;
    private final CurrentUserContext currentUserContext;

    public UserRoleAssignmentWorkspaceVO roleAssignmentWorkspace(Long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        List<UserAssignmentVO> assignments = assignmentLoader.findByUserId(userId);
        Map<Long, List<UserAssignedRoleVO>> rolesByOrgId = userMapper.selectAssignedRoles(userId).stream()
                .collect(Collectors.groupingBy(UserAssignedRoleVO::getOrgId));
        List<UserRoleOrganizationVO> organizations = new ArrayList<>();
        for (UserAssignmentVO assignment : assignments) {
            UserRoleOrganizationVO organization = new UserRoleOrganizationVO();
            organization.setOrg(assignment.getOrg());
            organization.setOrgNamePath(assignment.getOrgNamePath());
            organization.setEnabled(assignment.getEnabled());
            organization.setArchived(assignment.getArchived());
            organization.setPosition(assignment.getPosition());
            organization.setIsPrimary(assignment.getIsPrimary());
            organization.setRoles(rolesByOrgId.getOrDefault(assignment.getOrg().getId(), List.of()));
            organizations.add(organization);
        }
        UserRoleAssignmentWorkspaceVO result = new UserRoleAssignmentWorkspaceVO();
        result.setId(user.getId());
        result.setName(user.getName());
        result.setUsername(user.getUsername());
        result.setNumber(user.getNumber());
        result.setOrganizations(organizations);
        if (!"administrator".equals(user.getUsername())) {
            result.setDefaultRole(roleService.defaultRole().getRole());
        }
        return result;
    }

    @BizLog("分配用户角色")
    public void saveRoleAssignment(UserRoleAssignmentSaveForm form) {
        txService.saveRoleAssignment(form);
    }

    public List<String> permissions(String prefix) {
        if (currentUserContext.isAdministrator()) {
            return List.of("*");
        }
        return permissionService.getUserPermissionsByPrefix(
                currentUserContext.getUserId(), currentUserContext.getOptionalOrgId(), prefix);
    }
}
