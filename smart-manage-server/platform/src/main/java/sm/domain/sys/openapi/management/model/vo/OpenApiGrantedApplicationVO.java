package sm.domain.sys.openapi.management.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "API 授权影响范围中的第三方应用")
public record OpenApiGrantedApplicationVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "应用编码") String number,
        @Schema(description = "应用名称") String name,
        @Schema(description = "应用是否已启用") boolean enabled) {
}
