package sm.domain.sys.development.appworkspace.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按已保存的草稿版本发布")
public record WorkspaceFormulaPublishForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "保存后的并发版本") Integer version) {
}
