package sm.domain.sys.base.numberrule.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "规则使用情况，分类明细仅对有基础资料列表权限的用户可见")
public record NumberRuleUsageVO(
        @Schema(description = "是否为默认规则") boolean defaultRule,
        @Schema(description = "编号引用名称") String referenceName,
        @Schema(description = "是否由设计对象的发布版本维护") boolean managed,
        @Schema(description = "占用本规则的已发布对象名称") String designName,
        @Schema(description = "是否已产生流水") boolean hasCounter,
        @Schema(description = "自动分类数") int automaticCount,
        @Schema(description = "手工分类数") int manualCount,
        @Schema(description = "是否有权查看分类明细") boolean categoriesVisible,
        @Schema(description = "绑定分类明细") List<Category> categories) {
    @Schema(description = "引用当前规则的资料分类")
    public record Category(@Schema(description = "ID") Long id,
            @Schema(description = "分类编码") String number,
            @Schema(description = "名称") String name,
            @Schema(description = "节点编号模式") String numberMode,
            @Schema(description = "是否启用") Boolean enabled) {
    }
}
