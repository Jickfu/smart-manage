package sm.domain.sys.development.billconversion.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "重分配已合行的目标明细")
public record PushAllocationForm(@Schema(description = "目标对象") String objectKey, @Schema(description = "目标单") long id,
        @Schema(description = "组织") long expectedOrgId, @Schema(description = "目标数据版本") int version,
        @Schema(description = "目标行") long rowId, @Schema(description = "每次分配均需明确数量") List<Share> shares) {
    @Schema(description = "单笔数量")
    public record Share(@Schema(description = "关联标识") long relationId, @Schema(description = "新数量") String quantity) {
    }
}
