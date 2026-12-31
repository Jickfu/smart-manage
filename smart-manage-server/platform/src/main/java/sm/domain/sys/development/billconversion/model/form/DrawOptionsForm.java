package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "查询可从目标单据发起选单的已发布规则")
public record DrawOptionsForm(
        @Schema(description = "目标单据对象键") String targetKey,
        @Schema(description = "预期组织ID") long expectedOrgId) {
}
