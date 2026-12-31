package sm.domain.sys.development.billexchange.model.form;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按当前用户、组织和批次查询导入回执")
public record BillExchangeReceiptForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "导入时的发布版本") Integer publishedVersion,
        @Schema(description = "导入时的组织ID") Long expectedOrgId,
        @Schema(description = "整批请求标识") UUID requestId) {
}
