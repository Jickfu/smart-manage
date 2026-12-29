package sm.domain.sys.development.billdesign.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

@Schema(description = "单据设计摘要与详情")
public record BillDesignVO(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "单据名称") String name,
        @Schema(description = "草稿版本") Integer version,
        @Schema(description = "当前发布版本，零为未发布") Integer publishedVersion,
        @Schema(description = "详情返回的设计稿") BillDefinitionForm definition,
        @Schema(description = "当前已发布定义，供对照和恢复草稿") BillDefinitionForm installed) {

}
