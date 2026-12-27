package sm.domain.sys.openapi.management.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "已授权 API 的版本与代码注册摘要")
public record OpenApiGrantVO(
        @Schema(description = "API 操作标识") String operationKey,
        @Schema(description = "API 编码") String apiNumber,
        @Schema(description = "API 版本") String apiVersion,
        @Schema(description = "接口名称") String name,
        @Schema(description = "发布状态") String status,
        @Schema(description = "代码注册匹配状态") String registrationStatus,
        @Schema(description = "未注册或不匹配的原因") String registrationReason) {
}
