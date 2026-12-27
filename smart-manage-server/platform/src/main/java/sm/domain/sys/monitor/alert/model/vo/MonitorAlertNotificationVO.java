package sm.domain.sys.monitor.alert.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "告警通知入队记录，仅有邮件详情权限的管理员可见投递任务")
public record MonitorAlertNotificationVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "通知类型，故障、重复或恢复") String notificationType,
        @Schema(description = "发件箱状态，成功表示邮件任务已入队") String status,
        @Schema(description = "已尝试入队次数") int attemptCount,
        @Schema(description = "创建时间") LocalDateTime createTime,
        @Schema(description = "下次入队尝试时间") LocalDateTime nextAttemptTime,
        @Schema(description = "跳过原因或入队失败提示") String reason,
        @Schema(description = "邮件投递任务标识") Long emailTaskId,
        @Schema(description = "邮件任务实际投递状态") String deliveryStatus) {
}
