package sm.domain.sys.development.appworkspace.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.formula.contract.FormulaDefinition;

@Schema(description = "公式版本，包含仅设计端可见的用例")
public record WorkspaceFormulaVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "并发版本") Integer version,
        @Schema(description = "函数编码") String number,
        @Schema(description = "业务版本") int revision,
        @Schema(description = "是否已发布") boolean released,
        @Schema(description = "公式及已绑定的依赖") FormulaDefinition definition,
        @Schema(description = "按顺序排列的试算用例") List<Example> tests) {
    @Schema(description = "公式用例及期望值")
    public record Example(@Schema(description = "按顺序排列的输入值") List<Object> arguments, @Schema(description = "用例期望值") Object expected) {
    }
}
