package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "方案选定的流程发布版")
public record SolutionFlowForm(
        @Schema(description = "流程编码") String key,
        @Schema(description = "显式选定的来源发布版本") int version) {
}
