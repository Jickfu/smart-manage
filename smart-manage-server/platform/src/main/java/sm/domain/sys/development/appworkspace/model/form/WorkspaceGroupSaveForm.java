package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "新增或修改应用功能分组")
public record WorkspaceGroupSaveForm(
        @Schema(description = "领域与应用编码，以点分隔") @NotBlank String application,
        @Schema(description = "ID") Long id,
        @Schema(description = "修改时必填的分组并发版本，新增时留空") Integer version,
        @Schema(description = "应用内唯一的功能分组编码") @NotBlank @Size(max = 40) String number,
        @Schema(description = "分组名称") @NotBlank @Size(max = 100) String name,
        @Schema(description = "上级分组标识，顶级分组为空") Long parentId,
        @Schema(description = "同级分组顺序，较小者在前") @NotNull @PositiveOrZero Integer seq) {
}
