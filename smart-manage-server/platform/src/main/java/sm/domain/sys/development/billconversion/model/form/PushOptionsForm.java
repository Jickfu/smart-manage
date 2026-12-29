package sm.domain.sys.development.billconversion.model.form;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "列出有权使用且满足条件的下推规则")
public record PushOptionsForm(
        @Schema(description = "当前单据对象键") String objectKey,
        @Schema(description = "当前单据ID") long id,
        @Schema(description = "预期组织ID") long expectedOrgId,
        @Schema(description = "源单数据版本") Integer version,
        @Schema(description = "本次业务日期") LocalDate businessDate) {

}
