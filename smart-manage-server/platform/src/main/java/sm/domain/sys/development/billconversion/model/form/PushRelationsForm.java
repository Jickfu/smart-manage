package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "查看当前单据的上下游")
public record PushRelationsForm(
        @Schema(description = "当前单据对象键") String objectKey,
        @Schema(description = "当前单据ID") long id,
        @Schema(description = "预期组织ID") long expectedOrgId) {

}
