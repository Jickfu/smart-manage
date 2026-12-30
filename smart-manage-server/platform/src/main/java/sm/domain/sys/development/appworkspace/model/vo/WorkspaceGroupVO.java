package sm.domain.sys.development.appworkspace.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "当前应用内的功能分组")
public record WorkspaceGroupVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "应用内唯一的功能分组编码") String number,
        @Schema(description = "分组名称") String name,
        @Schema(description = "上级分组标识，顶级分组为空") Long parentId,
        @Schema(description = "同级分组顺序，较小者在前") Integer seq,
        @Schema(description = "分组并发版本") Integer version) {
}
