package sm.domain.sys.message.email.model.form;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "重新发送邮件请求")
public record EmailRetryForm(
        @Schema(description = "ID") @NotNull Long id,
        @Schema(description = "本次重发的请求标识，同一次操作重试时保持不变") @NotNull UUID requestId) {
}
