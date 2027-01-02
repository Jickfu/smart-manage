package sm.domain.sys.development.billconversion.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillPreparation;

@Schema(description = "多单试算与确认回执")
public record PushBatchVO(@Schema(description = "预览摘要") String confirmation,
        @Schema(description = "待确认分组") List<Group> groups, @Schema(description = "已生成单据") List<PushReceiptVO> receipts,
        @Schema(description = "原目标已删除或不可见的组数") int unavailableCount) {
    @Schema(description = "目标组")
    public record Group(@Schema(description = "业务日期") String businessDate, @Schema(description = "有权查看的预览") BillPreparation preview,
            @Schema(description = "每个目标行对应的分配序号，起始为1") List<List<Integer>> allocations) {
    }
}
