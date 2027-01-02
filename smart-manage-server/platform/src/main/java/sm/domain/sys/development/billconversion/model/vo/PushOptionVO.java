package sm.domain.sys.development.billconversion.model.vo;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "可用的转换规则")
public record PushOptionVO(
        @Schema(description = "转换规则ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long ruleId,
        @Schema(description = "规则发布版本") int publishedVersion,
        @Schema(description = "规则名称") String name,
        @Schema(description = "目标对象键") String targetKey,
        @Schema(description = "目标单据名称") String targetName,
        @Schema(description = "是否允许重复下推") boolean allowRepeat,
        @Schema(description = "是否配置保存时累计反写") boolean hasWriteback,
        @Schema(description = "按源行限制数量的分录，空集合表示整单下推") List<QuantityEntry> quantityEntries,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) @Schema(description = "需按组确认的分配信息") Distribution distribution) {
    public PushOptionVO(long ruleId, int publishedVersion, String name, String targetKey, String targetName, boolean allowRepeat, boolean hasWriteback, List<QuantityEntry> quantityEntries) {
        this(ruleId, publishedVersion, name, targetKey, targetName, allowRepeat, hasWriteback, quantityEntries, null);
    }
    @Schema(description = "运行时分配项")
    public record Distribution(@Schema(description = "允许追加") boolean append, @Schema(description = "可指定原明细合入") boolean merge, @Schema(description = "目标定义版本") int targetVersion,
            @Schema(description = "分配参数") List<Parameter> parameters) {
    }

    @Schema(description = "按目标字段声明的参数")
    public record Parameter(@Schema(description = "稳定标识") String fieldId, @Schema(description = "名称") String name,
            @Schema(description = "类型") String type, @Schema(description = "作用域") String scope) {
    }

    @Schema(description = "绑定源数量和目标数量的逐行转换")
    public record QuantityEntry(
            @Schema(description = "源分录稳定标识") String sourceEntryId,
            @Schema(description = "源分录名称") String sourceEntryName,
            @Schema(description = "目标分录稳定标识") String targetEntryId,
            @Schema(description = "目标分录名称") String targetEntryName,
            @Schema(description = "源数量字段名称") String fieldName,
            @Schema(description = "有效位数上限") int precision,
            @Schema(description = "小数位数上限") int scale,
            @Schema(description = "符合本次规则行条件的源行") List<QuantityRow> rows) {
    }

    @Schema(description = "当前规则下的源行额度，所有数量使用十进制文本")
    public record QuantityRow(
            @Schema(description = "源行ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long id,
            @Schema(description = "源单中从一开始的行号") int position,
            @Schema(description = "已授权的源行摘要") String label,
            @Schema(description = "源行原数量") String quantity,
            @Schema(description = "有效下游已推量") String used,
            @Schema(description = "本次可推量") String remaining) {
    }

}
