package sm.domain.sys.development.appworkspace.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "试算部署函数、已发布公式或者未保存的公式草稿")
public record WorkspaceFormulaTestForm(
        @Schema(description = "已有函数的版本键，与草稿互斥") String key,
        @Schema(description = "未保存的草稿，与版本键互斥") WorkspaceFormulaForm draft,
        @Schema(description = "已有函数使用的试算参数，草稿使用自身用例") List<WorkspaceFormulaForm.Example> tests) {
}
