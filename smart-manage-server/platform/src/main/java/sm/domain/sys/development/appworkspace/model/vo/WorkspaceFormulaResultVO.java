package sm.domain.sys.development.appworkspace.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "一项函数试算结果")
public record WorkspaceFormulaResultVO(
        @Schema(description = "实际结果") Object actual,
        @Schema(description = "提供期望值时是否一致，未提供时为空") Boolean matches) {
}
