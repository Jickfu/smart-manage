package sm.domain.sys.openapi.home.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放平台版本统计")
public record OpenApiCatalogCountVO(
        @Schema(description = "状态为已发布的 API 版本数") long published) {
}
