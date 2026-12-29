package sm.domain.sys.development.billdesign.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "发起审批时冻结的单据页面和材料")
public record BillApprovalVO(
        @Schema(description = "提交时的单据发布版本") Integer publishedVersion,
        @Schema(description = "审批只读页面") BillRuntimeVO.Page definition,
        @Schema(description = "单据及明细快照") BillRecordVO record) {
}
