package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "操作已保存的菜单编排")
public record WorkspaceMenusCommandForm(
        @Schema(description = "领域与应用编码") @NotBlank String application,
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "草稿版本") @NotNull Integer version) {
}
