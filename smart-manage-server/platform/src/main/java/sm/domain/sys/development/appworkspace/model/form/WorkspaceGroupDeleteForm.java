package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "删除当前应用内的空分组")
public record WorkspaceGroupDeleteForm(
        @Schema(description = "领域与应用编码，以点分隔") @NotBlank String application,
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "删除时核对的分组并发版本") @NotNull Integer version) {
}
