package sm.domain.sys.development.billconversion.model.form;

import java.time.LocalDate;
import java.util.List;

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
        @Schema(description = "同一次请求重试时保持不变的UUID") String requestId,
        @Schema(description = "按原源行选择的本次下推数量，整单规则不传") List<Quantity> quantities) {
    public PushExecuteForm(String objectKey, long id, long expectedOrgId, Integer version, LocalDate businessDate, long ruleId, int publishedVersion, String requestId) {
        this(objectKey, id, expectedOrgId, version, businessDate, ruleId, publishedVersion, requestId, List.of());
    }

    @Schema(description = "规则已绑定的源行及本次数量")
    public record Quantity(
            @Schema(description = "源分录稳定标识") String sourceEntryId,
            @Schema(description = "源分录行ID") long sourceRowId,
            @Schema(description = "本次下推数量的十进制文本") String quantity) {
    }

}
