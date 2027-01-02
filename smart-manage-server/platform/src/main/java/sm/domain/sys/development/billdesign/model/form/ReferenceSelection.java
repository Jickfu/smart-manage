package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "引用候选的常规条件与条件分支")
public record ReferenceSelection(
        @Schema(description = "始终满足的基本条件") Group base,
        @Schema(description = "依次追加的条件规则") List<Branch> branches,
        @Schema(description = "在列表选择候选时复用，来源须有唯一取值") Boolean applyToList) {
    @Schema(description = "条件成立和不成立时追加的候选条件")
    public record Branch(
            @Schema(description = "规则名称") String name,
            @Schema(description = "是否启用") Boolean enabled,
            @Schema(description = "判断本单数据的前提") Group when,
            @Schema(description = "前提成立时追加的条件") Group thenGroup,
            @Schema(description = "前提不成立时追加的条件") Group elseGroup) {
    }

    @Schema(description = "全部或任一条件成立，可包含子组")
    public record Group(
            @Schema(description = "ALL 全部满足或 ANY 任一满足") String match,
            @Schema(description = "组内比较条件") List<Term> conditions,
            @Schema(description = "嵌套条件组") List<Group> groups) {
    }

    @Schema(description = "引用筛选的单次比较")
    public record Term(
            @Schema(description = "前提取本单字段标识，候选条件取目标属性") String attribute,
            @Schema(description = "比较运算符") String operator,
            @Schema(description = "固定比较值") String value,
            @Schema(description = "提供比较值的单头或同行字段标识") String fieldId,
            @Schema(description = "比较值取自单选引用时的公开属性") String property) {
    }
}
