package sm.domain.sys.openapi.home.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放平台第三方应用统计")
public record OpenApiApplicationCountVO(
        @Schema(description = "已启用的第三方应用数") long enabled) {
}
