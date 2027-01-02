package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.formula.contract.FormulaDefinition;

@Schema(description = "实体业务规则，条件引用当前行、父行或单头的稳定字段标识")
public record BillRuleForm(
        @Schema(description = "规则稳定标识") String id,
        @Schema(description = "规则名称") String name,
        @Schema(description = "是否启用") Boolean enabled,
        @Schema(description = "目标字段标识，决定执行实体") String targetId,
        @Schema(description = "显示、只读、计算、必填或校验") String action,
        @Schema(description = "校验阶段，SAVE 同时适用于提交，SUBMIT 只在提交生效") String stage,
        @Schema(description = "ALL 或 ANY") String match,
        @Schema(description = "顺序条件组，空组始终成立") List<Test> conditions,
        @Schema(description = "条件成立时的取值") Value whenTrue,
        @Schema(description = "条件不成立时的取值") Value whenFalse,
        @Schema(description = "校验失败提示") String message) {

    @Schema(description = "单个比较条件")
    public record Test(
            @Schema(description = "左侧字段标识") String fieldId,
            @Schema(description = "单选引用的公开属性") String property,
            @Schema(description = "比较运算符") String operator,
            @Schema(description = "右侧字段标识或留空使用固定值") String otherId,
            @Schema(description = "固定值") Object literal) {
    }

    @Schema(description = "类型化赋值，函数参数由绑定顺序确定")
    public record Value(
            @Schema(description = "固定值、字段、合计、计数、首行或纯函数") String kind,
            @Schema(description = "来源字段标识") String fieldId,
            @Schema(description = "单选引用的公开属性") String property,
            @Schema(description = "固定值") Object literal,
            @Schema(description = "有版本的函数键") String key,
            @Schema(description = "随宿主冻结的组合公式") FormulaDefinition formula,
            @Schema(description = "函数参数") List<Value> arguments) {
    }
}
