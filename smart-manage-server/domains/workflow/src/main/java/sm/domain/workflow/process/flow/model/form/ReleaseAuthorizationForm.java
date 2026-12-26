package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "变更发布版本的自动执行授权表单")
public record ReleaseAuthorizationForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version,
        @Schema(description = "是否授权当前版本执行脚本、业务动作或变量消息模板") @NotNull Boolean enabled,
        @Schema(description = "操作原因，最多 500 字") @NotBlank String reason) {
}
