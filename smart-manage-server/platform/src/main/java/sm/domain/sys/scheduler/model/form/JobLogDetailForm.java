package sm.domain.sys.scheduler.model.form;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "任务执行实例详情查询")
public record JobLogDetailForm(
        @NotNull(message = "ID 不能为空") @Schema(description = "ID") Long id,
        @NotNull(message = "开始时间不能为空") @Schema(description = "开始时间，按秒与 ID 共同定位月度分区记录") LocalDateTime startTime) {
}
