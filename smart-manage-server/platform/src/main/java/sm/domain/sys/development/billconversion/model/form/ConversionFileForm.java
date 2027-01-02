package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "独立转换规则文件，仅含业务编码、名称和规则正文")
public record ConversionFileForm(
        @Schema(description = "规则编码") String number,
        @Schema(description = "规则名称") String name,
        @Schema(description = "规则正文") ConversionRuleForm rule) {
}
