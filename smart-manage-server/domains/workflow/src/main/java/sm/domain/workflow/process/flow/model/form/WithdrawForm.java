package sm.domain.workflow.process.flow.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "申请人撤回本轮流程表单")
public record WithdrawForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "乐观锁版本号") @NotNull Integer version,
        @Schema(description = "请求唯一标识，同一次操作重试时保持不变") @NotBlank String requestId) {
}
