package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "预检应用方案")
public record SolutionPlanForm(
        @Schema(description = "方案 ZIP 的 Base64 编码，解码后不超过 2 MiB") String content) {
}
