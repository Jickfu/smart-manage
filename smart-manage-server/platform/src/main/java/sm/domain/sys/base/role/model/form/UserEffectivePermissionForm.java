package sm.domain.sys.base.role.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "按任职查询用户有效权限")
public class UserEffectivePermissionForm {
    @jakarta.validation.constraints.NotNull(message = "用户ID不能为空")
    @Schema(description = "用户ID")
    private Long userId;
    @Schema(description = "任职组织ID")
    private Long orgId;
}
