package sm.domain.sys.base.role.service;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.role.mapper.AuthorizationQueryMapper;
import sm.domain.sys.base.role.model.form.RoleMemberForm;
import sm.domain.sys.base.role.model.form.UserEffectivePermissionForm;
import sm.domain.sys.base.role.model.vo.PermissionUsageVO;
import sm.domain.sys.base.role.model.vo.RoleMembersVO;
import sm.domain.sys.base.role.model.vo.UserEffectivePermissionVO;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/** 只供管理员核对授权来源，实际请求鉴权仍由统一身份上下文和权限解析器执行。 */
@Service
@RequiredArgsConstructor
public class AuthorizationQueryService {
    private final AuthorizationQueryMapper mapper;
    private final BusinessResourceRegistry resources;

    public UserEffectivePermissionVO effectivePermissions(UserEffectivePermissionForm form) {
        Long userId = form.getUserId();
        var user = mapper.selectUser(userId);
        if (user == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        var assignments = mapper.selectAssignments(userId);
        user.setAssignments(assignments);
        user.setRoles(List.of());
        user.setPermissions(List.of());
        user.setScopes(List.of());
        // 未指定时优先主职。显式传来的旧组织不能静默回退到其他任职。
        if (assignments.isEmpty() && form.getOrgId() == null) {
            return user;
        }
        var selected = assignments.stream().filter(item -> form.getOrgId() == null || item.getOrgId().equals(form.getOrgId()))
                .findFirst().orElseThrow(() -> new BizException(ResultEnum.DATA_CONFLICT, "任职已变化，请重新打开核对"));
        Long orgId = selected.getOrgId();
        user.setOrgId(orgId);
        if (!user.getAdministrator()) {
            user.setRoles(mapper.selectRoles(userId, orgId));
            if (user.getEnabled() && selected.getEnabled() && !selected.getArchived()) {
                user.setPermissions(mapper.selectPermissions(userId, orgId));
                user.setScopes(mapper.selectScopes(userId, orgId));
                user.setScopeResources(resources.scopeResources().entrySet().stream()
                        .map(entry -> new UserEffectivePermissionVO.Resource(entry.getKey(), entry.getValue().name(), entry.getValue().enabled(),
                                entry.getValue().actions().stream().sorted().toList()))
                        .toList());
            }
        }
        return user;
    }

    public RoleMembersVO members(RoleMemberForm form) {
        var result = mapper.selectMemberSummary(form.getRoleId());
        if (result == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "角色不存在");
        }
        // 普通角色只从角色关系索引查成员。只有默认角色可能需要展开全部有效任职。
        boolean includeInherited = result.getDefaultRole() && form.getSource() != RoleMemberForm.Source.MANUAL;
        var page = mapper.selectMembers(new Page<>(form.getPageNum(), form.getPageSize()), form, includeInherited);
        result.setPage(PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), page.getRecords()));
        return result;
    }

    public PermissionUsageVO usage(Long id) {
        var result = mapper.selectPermission(id);
        if (result == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "权限不存在");
        }
        result.setRoles(mapper.selectRoleReferences(id));
        result.setMenus(mapper.selectMenuReferences(id));
        return result;
    }
}
