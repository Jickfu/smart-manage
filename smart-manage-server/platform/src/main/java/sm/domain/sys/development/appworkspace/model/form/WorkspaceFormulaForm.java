package sm.domain.sys.development.appworkspace.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;

@Schema(description = "公式草稿。引用其他公式时由服务端解析已发布版本，客户端不能指定依赖正文")
public record WorkspaceFormulaForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "编辑中的并发版本，新增时为空") Integer version,
        @Schema(description = "函数编码，从小写字母开始") String number,
        @Schema(description = "业务版本，从一递增") int revision,
        @Schema(description = "函数名称") String name,
        @Schema(description = "函数用途") String description,
        @Schema(description = "顺序固定的参数结构") List<Parameter> parameters,
        @Schema(description = "返回值类型") String returnType,
        @Schema(description = "只包含形参、常量和函数调用的表达式") String expression,
        @Schema(description = "仅在开发环境使用的试算用例") List<Example> tests) {
    @Schema(description = "试算用例，数值与日期采用文本传递")
    public record Example(@Schema(description = "与形参顺序对应的输入值") List<Object> arguments,
            @Schema(description = "期望值，留空只显示实际结果") Object expected) {
    }
}
