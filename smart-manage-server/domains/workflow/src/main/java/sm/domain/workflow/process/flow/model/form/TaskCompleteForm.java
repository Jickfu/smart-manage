package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "办理审批或人工任务表单")
public record TaskCompleteForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version,
        @Schema(description = "请求唯一标识，同一次操作重试时保持不变") @NotBlank String requestId,
        @Schema(description = "是否同意，人工办理须为 true") @NotNull Boolean approved,
        @Schema(description = "审批意见或办理内容，驳回和人工办理时必填，最多 2000 字") String opinion) {
}
