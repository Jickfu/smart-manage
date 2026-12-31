package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "执行已发布的自定义单据操作")
public record BillExecuteForm(
        @Schema(description = "业务对象键") String objectKey,
        @Schema(description = "单据发布版本") Integer publishedVersion,
        @Schema(description = "页面打开时的任职组织") Long expectedOrgId,
        @Schema(description = "ID") Long id,
        @Schema(description = "执行前单据版本") Integer version,
        @Schema(description = "操作编码") String command) {
}
