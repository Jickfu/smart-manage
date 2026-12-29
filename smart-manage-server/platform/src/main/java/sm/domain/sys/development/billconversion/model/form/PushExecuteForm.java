package sm.domain.sys.development.billconversion.model.form;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按指定发布版本正式下推")
public record PushExecuteForm(
        @Schema(description = "当前单据对象键") String objectKey,
        @Schema(description = "当前单据ID") long id,
        @Schema(description = "预期组织ID") long expectedOrgId,
        @Schema(description = "源单数据版本") Integer version,
        @Schema(description = "本次业务日期") LocalDate businessDate,
        @Schema(description = "转换规则ID") long ruleId,
        @Schema(description = "规则发布版本") int publishedVersion,
        @Schema(description = "同一次请求重试时保持不变的UUID") String requestId) {

}
