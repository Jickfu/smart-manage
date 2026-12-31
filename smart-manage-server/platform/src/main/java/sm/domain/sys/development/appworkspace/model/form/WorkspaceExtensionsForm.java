package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按环境当前登记的扩展查询应用内绑定")
public record WorkspaceExtensionsForm(
        @NotBlank @Schema(description = "领域与应用编码，以点分隔") String application,
        @NotNull @Schema(description = "为真查看已保存草稿，否则读取各资源最新发布版") Boolean draft) {
}
