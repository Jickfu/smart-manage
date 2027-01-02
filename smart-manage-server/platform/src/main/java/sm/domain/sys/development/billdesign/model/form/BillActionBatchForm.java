package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "同一已发布操作的多选执行请求")
public record BillActionBatchForm(
        @Schema(description = "业务对象键") String objectKey,
        @Schema(description = "单据发布版本") Integer publishedVersion,
        @Schema(description = "页面打开时的任职组织") Long expectedOrgId,
        @Schema(description = "操作编码") String command,
        @Schema(description = "发布定义中的批量方式") String batchMode,
        @Schema(description = "按本次选择顺序提交的单据") List<Item> records) {
    @Schema(description = "单据与版本")
    public record Item(
            @Schema(description = "ID") Long id,
            @Schema(description = "单据版本") Integer version) {
    }
}
