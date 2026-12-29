package sm.domain.sys.development.billconversion.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "规则诊断，row 为候选行序号")
public record ConversionIssueVO(
        @Schema(description = "单头或分录作用域") String scope,
        @Schema(description = "字段稳定标识") String fieldId,
        @Schema(description = "候选行序号，从1开始，单头为空") Integer row,
        @Schema(description = "安全诊断信息") String message) {
}
