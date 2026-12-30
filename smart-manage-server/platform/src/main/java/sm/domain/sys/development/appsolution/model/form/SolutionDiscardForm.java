package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "放弃目标端候选")
public record SolutionDiscardForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "候选并发版本") Integer version) {
}
