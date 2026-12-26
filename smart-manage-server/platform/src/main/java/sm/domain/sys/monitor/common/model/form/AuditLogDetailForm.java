package sm.domain.sys.monitor.common.model.form;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "审计日志详情查询")
public record AuditLogDetailForm(
        @NotNull(message = "ID 不能为空") @Schema(description = "ID") Long id,
        @NotNull(message = "创建时间不能为空") @Schema(description = "创建时间，按秒与 ID 共同定位月度分区记录") LocalDateTime createTime) {
}
