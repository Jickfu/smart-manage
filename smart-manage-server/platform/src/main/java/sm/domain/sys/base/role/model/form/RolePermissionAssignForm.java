package sm.domain.sys.base.role.model.form;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 角色权限分配命令。
 */
@Schema(description = "角色权限关联分配输入表单")
@Data
public class RolePermissionAssignForm {
    @Schema(description = "角色ID")
    @NotNull(message = "角色ID不能为空")
    private Long roleId;

    @Schema(description = "编辑时角色是否为全局默认角色，用于复核影响范围")
    @NotNull
    private Boolean expectedDefaultRole;

    @Schema(description = "开始编辑时的全部权限 ID，原本没有权限时传空列表")
    @NotNull(message = "缺少原权限列表，请刷新核对")
    private List<@NotNull Long> expectedPermissionIds;

    @Schema(description = "本次保存的全部权限 ID，清空权限时传空列表")
    @NotNull(message = "权限列表不能为空")
    private List<@NotNull Long> permissionIds;
}
