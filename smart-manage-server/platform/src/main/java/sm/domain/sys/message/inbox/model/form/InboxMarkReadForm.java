package sm.domain.sys.message.inbox.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 批量修改当前用户消息已读状态。
 */
@Schema(description = "站内消息收件箱标记已读输入表单")
public record InboxMarkReadForm(
        @Schema(description = "批量修改阅读状态的完整收件键列表，重复键按一条处理") @NotEmpty(message = "收件记录不能为空") @Size(max = 100, message = "单次最多处理100条消息") List<@NotNull(message = "收件键不能为空") @Valid InboxReceiptKeyForm> receipts) {
}
