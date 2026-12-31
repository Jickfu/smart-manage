package sm.domain.sys.development.appworkspace.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "保存完整导航草稿，不写运行菜单")
public record WorkspaceMenusSaveForm(
        @Schema(description = "领域与应用编码") @NotBlank String application,
        @Schema(description = "开始编排的运行目录版本") @NotBlank String baseline,
        @Schema(description = "ID") Long id,
        @Schema(description = "原草稿版本，首次保存为空") Integer version,
        @Schema(description = "完整菜单项") @NotEmpty List<@NotNull @Valid WorkspaceMenuForm> items) {
}
