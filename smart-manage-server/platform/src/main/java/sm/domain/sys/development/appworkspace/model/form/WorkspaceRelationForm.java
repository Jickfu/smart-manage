package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "查看开发资源直接关联")
public record WorkspaceRelationForm(
        @NotBlank @Schema(description = "领域与应用编码，以点分隔") String application,
        @NotBlank @Schema(description = "资源类型") String kind,
        @NotBlank @Size(max = 160) @Schema(description = "资源的本地标识") String resourceId) {
}
