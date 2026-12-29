package sm.domain.sys.development.billconversion.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "单次试算取值依据，sourceRowIds 仅包含本次使用的源行")
public record ConversionTraceVO(
        @Schema(description = "单头或分录作用域") String scope,
        @Schema(description = "字段稳定标识") String fieldId,
        @Schema(description = "候选行序号，从1开始，单头为空") Integer row,
        @Schema(description = "参与计算的源分录行ID") List<Long> sourceRowIds,
        @Schema(description = "取值过程说明") String description,
        @Schema(description = "取值内容") Object value) {
}
