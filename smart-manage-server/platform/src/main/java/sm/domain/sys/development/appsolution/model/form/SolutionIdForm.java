package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用方案查询")
public record SolutionIdForm(
        @Schema(description = "ID") Long id) {
}
