package sm.domain.sys.base.org.contract;

import io.swagger.v3.oas.annotations.media.Schema;

/** 组织变更预览中的引用分类及数量，不披露使用方的明细。 */
@Schema(description = "组织业务引用统计")
public record OrgReferenceCount(@Schema(description = "引用类别") String label, @Schema(description = "引用数量") long count) {
}
