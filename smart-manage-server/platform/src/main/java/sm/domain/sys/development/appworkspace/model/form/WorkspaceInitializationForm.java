package sm.domain.sys.development.appworkspace.model.form;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按本地发布版本和当前组织初始化一组基础资料")
public record WorkspaceInitializationForm(
        @NotBlank @Size(max = 81) @Schema(description = "领域与应用编码") String application,
        @NotBlank @Size(max = 120) @Schema(description = "基础资料对象键") String objectKey,
        @Positive @Schema(description = "本地发布版本") int publishedVersion,
        @Positive @Schema(description = "预期任职组织ID") long expectedOrgId,
        @NotNull @Schema(description = "同次提交重试沿用的请求标识") UUID requestId) {
}
