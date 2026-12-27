package sm.domain.sys.openapi.home.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放平台最近失败的调用摘要")
public record OpenApiRecentFailureVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "请求时间，与日志 ID 共同定位详情") LocalDateTime requestTime,
        @Schema(description = "已识别的操作标识，未识别时为空") String operationKey,
        @Schema(description = "已识别的第三方应用编码，未识别时为空") String applicationNumber,
        @Schema(description = "失败的结果类型") String resultType) {
}
