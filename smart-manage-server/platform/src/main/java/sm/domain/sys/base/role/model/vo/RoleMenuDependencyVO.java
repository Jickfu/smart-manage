package sm.domain.sys.base.role.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "角色分配中页面入口和父分组的权限关系")
public class RoleMenuDependencyVO {
    @Schema(description = "页面入口权限 ID")
    private Long permissionId;
    @Schema(description = "父分组权限 ID")
    private Long groupPermissionId;
}
