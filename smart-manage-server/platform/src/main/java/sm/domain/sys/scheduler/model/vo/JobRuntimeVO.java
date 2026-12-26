package sm.domain.sys.scheduler.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

/** 任务详情只读取最近一次执行的时间和状态。 */
@Schema(description = "最近一次执行摘要")
public record JobRuntimeVO(
        @Schema(description = "开始时间") LocalDateTime startTime,
        @Schema(description = "执行状态") String status) {
}
