package sm.domain.sys.development.billconversion.model.vo;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "直接上下游单据")
public record PushRelationVO(
        @Schema(description = "关联方向") String direction,
        @Schema(description = "关联对象键") String objectKey,
        @Schema(description = "单据名称") String name,
        @Schema(description = "关联单据ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long id,
        @Schema(description = "单据编号") String number,
        @Schema(description = "当前能否编辑") boolean editable,
        @Schema(description = "目标是否已删除") boolean deleted,
        @Schema(description = "下推时的规则名称") String ruleName,
        @Schema(description = "下推时的规则发布版本") int publishedVersion,
        @Schema(description = "下推时间") LocalDateTime createdAt,
        @Schema(description = "逐行转换的明细关系") List<Row> rows, @Schema(description = "单次关联标识") @JsonFormat(shape = JsonFormat.Shape.STRING) long relationId) {
    @Schema(description = "下推明细关联")
    public record Row(
            @Schema(description = "源分录名称") String sourceEntryName,
            @Schema(description = "源行ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long sourceRowId,
            @Schema(description = "目标分录名称") String targetEntryName,
            @Schema(description = "目标行ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long targetRowId,
            @Schema(description = "目标行是否已删除") boolean deleted,
            @Schema(description = "目标行最后保存的数量，删除后不再占用额度") String quantity,
            @Schema(description = "本次下推时选择的原始数量") String originalQuantity) {
    }
}
