package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "指定单据审批轮次")
public record BillApprovalForm(
        @Schema(description = "单据对象键") String objectKey,
        @Schema(description = "ID") Long id,
        @Schema(description = "审批实例标识") Long instanceId) {
}
