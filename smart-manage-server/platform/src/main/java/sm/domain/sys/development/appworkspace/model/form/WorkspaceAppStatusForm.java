package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "变更受管应用的在线状态")
public record WorkspaceAppStatusForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "应用版本") @NotNull Integer version,
        @Schema(description = "是否上线") @NotNull Boolean enabled) {
}
