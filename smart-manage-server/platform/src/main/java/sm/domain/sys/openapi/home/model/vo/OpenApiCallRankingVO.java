package sm.domain.sys.openapi.home.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放平台近二十四小时调用排行项")
public record OpenApiCallRankingVO(
        @Schema(description = "操作标识或第三方应用编码") String key,
        @Schema(description = "近二十四小时的调用量") long total) {
}
