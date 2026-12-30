package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "查询应用的功能分组")
public record WorkspaceGroupsForm(
        @Schema(description = "领域与应用编码，以点分隔") @NotBlank String application) {
}
