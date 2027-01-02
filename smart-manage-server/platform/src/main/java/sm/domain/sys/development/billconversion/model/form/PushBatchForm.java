package sm.domain.sys.development.billconversion.model.form;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "多单下推及追加确认，目标值由服务端按规则重新计算")
public record PushBatchForm(
        @Schema(description = "源对象") String objectKey, @Schema(description = "组织") long expectedOrgId,
        @Schema(description = "规则") long ruleId, @Schema(description = "发布版本") int publishedVersion,
        @Schema(description = "业务日期") LocalDate businessDate, @Schema(description = "请求UUID") String requestId,
        @Schema(description = "追加目标") Long targetId, @Schema(description = "目标数据版本") Integer targetVersion,
        @Schema(description = "选择与分配") List<Part> parts, @Schema(description = "预览结果摘要") String confirmation) {
    @Schema(description = "单次分配")
    public record Part(@Schema(description = "来源单据") long id, @Schema(description = "单据版本") int version,
            @Schema(description = "源行ID") long rowId, @Schema(description = "本次数量") String quantity,
            @Schema(description = "规则声明的参数值") Map<String, String> parameters,
            @Schema(description = "明确要合入的原行") Long mergeRowId) {
    }
}
