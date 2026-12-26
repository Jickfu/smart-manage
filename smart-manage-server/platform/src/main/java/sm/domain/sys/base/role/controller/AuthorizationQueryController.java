package sm.domain.sys.base.role.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.permission.constant.PermissionManagementPermission;
import sm.domain.sys.base.role.constant.RolePermission;
import sm.domain.sys.base.role.model.form.RoleMemberForm;
import sm.domain.sys.base.role.model.form.UserEffectivePermissionForm;
import sm.domain.sys.base.role.model.vo.PermissionUsageVO;
import sm.domain.sys.base.role.model.vo.RoleMembersVO;
import sm.domain.sys.base.role.model.vo.UserEffectivePermissionVO;
import sm.domain.sys.base.role.service.AuthorizationQueryService;
import sm.domain.sys.base.user.constant.UserPermission;
import sm.system.form.IdForm;
import sm.system.response.Result;

@Tag(name = "授权关系查询")
@RestController
@RequiredArgsConstructor
public class AuthorizationQueryController {
    private final AuthorizationQueryService service;

    @PostMapping("/sys/base/user/effectivePermissions")
    @Operation(summary = "核对用户当前任职的有效权限")
    @SaCheckPermission(UserPermission.EFFECTIVE_PERMISSIONS)
    public Result<UserEffectivePermissionVO> effectivePermissions(@RequestBody @Valid UserEffectivePermissionForm form) {
        return Result.success(service.effectivePermissions(form));
    }

    @PostMapping("/sys/base/role/members")
    @Operation(summary = "查询角色成员")
    @SaCheckPermission(RolePermission.MEMBERS)
    public Result<RoleMembersVO> members(@RequestBody @Valid RoleMemberForm form) {
        return Result.success(service.members(form));
    }

    @PostMapping("/sys/base/permission/usage")
    @Operation(summary = "查询权限归属与引用")
    @SaCheckPermission(PermissionManagementPermission.USAGE)
    public Result<PermissionUsageVO> usage(@RequestBody @Valid IdForm form) {
        return Result.success(service.usage(form.getId()));
    }
}
