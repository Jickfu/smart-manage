package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "启停流程方案表单")
public record BindingEnableForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version,
        @Schema(description = "是否启用方案") @NotNull Boolean enabled) {
}
