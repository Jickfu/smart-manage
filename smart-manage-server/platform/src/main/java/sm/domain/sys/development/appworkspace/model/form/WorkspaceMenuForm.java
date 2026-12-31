package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.menu.model.form.MenuSaveForm;

@Schema(description = "导航编排中的单项，尚未落库的父分组按编码关联")
public record WorkspaceMenuForm(
        @Schema(description = "菜单内容") @NotNull @Valid MenuSaveForm menu,
        @Schema(description = "父分组编码，根项为空") @Size(max = 255) String parentNumber,
        @Schema(description = "是否启用") @NotNull Boolean enabled) {
}
