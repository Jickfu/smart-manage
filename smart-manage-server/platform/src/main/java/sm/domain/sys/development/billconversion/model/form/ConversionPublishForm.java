package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "发布已保存的规则")
public record ConversionPublishForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "预期草稿版本") Integer version) {

}
