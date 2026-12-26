package sm.domain.sys.base.role.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.domain.sys.base.permission.model.vo.PermissionSelectVO;

@Data
@Schema(description = "角色权限分配工作区")
public class RolePermissionWorkspaceVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "角色编码")
    private String number;
    @Schema(description = "角色名称")
    private String name;
    @Schema(description = "是否为所有有效任职普通用户继承的默认角色")
    private boolean defaultRole;
    @Schema(description = "编辑前的完整权限 ID 集合")
    private List<Long> permissionIds;
    @Schema(description = "可分配的权限及已授予的管理员专属权限")
    private List<PermissionSelectVO> permissions;
    @Schema(description = "已启用页面入口所需父分组的权限关系")
    private List<RoleMenuDependencyVO> menuDependencies;
}
