package sm.domain.sys.openapi.home.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放平台一小时调用统计")
public record OpenApiHourlyCallsVO(
        @Schema(description = "区间起点，北京时间，包含该时刻") LocalDateTime startTime,
        @Schema(description = "该小时的调用量") long total,
        @Schema(description = "该小时未成功的调用量") long failed) {
}
