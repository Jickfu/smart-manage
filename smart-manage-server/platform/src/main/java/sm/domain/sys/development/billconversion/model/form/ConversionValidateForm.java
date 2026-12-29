package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "校验未保存的规则")
public record ConversionValidateForm(
        @Schema(description = "当前规则") ConversionRuleForm rule) {

}
