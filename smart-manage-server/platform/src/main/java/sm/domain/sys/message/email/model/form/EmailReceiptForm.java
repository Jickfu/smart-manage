package sm.domain.sys.message.email.model.form;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "手工发信请求回执查询")
public record EmailReceiptForm(
        @Schema(description = "发送请求标识") @NotNull UUID requestId) {
}
