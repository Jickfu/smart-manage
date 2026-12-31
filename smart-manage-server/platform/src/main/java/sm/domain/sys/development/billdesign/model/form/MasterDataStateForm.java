package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "基础资料启用、停用命令")
public record MasterDataStateForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "页面所用的发布版本") Integer publishedVersion,
        @Schema(description = "编辑时所在组织") Long expectedOrgId,
        @Schema(description = "ID") Long id,
        @Schema(description = "资料并发版本") Integer version) {
}
