package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "改派未办理任务表单")
public record TaskReassignForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version,
        @Schema(description = "新办理人 ID") @NotNull Long userId,
        @Schema(description = "操作原因，最多 500 字") @NotBlank String reason) {
}
