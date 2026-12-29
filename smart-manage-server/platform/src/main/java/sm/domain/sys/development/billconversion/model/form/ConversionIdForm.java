package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "查询转换规则")
public record ConversionIdForm(
        @Schema(description = "ID") Long id) {

}
