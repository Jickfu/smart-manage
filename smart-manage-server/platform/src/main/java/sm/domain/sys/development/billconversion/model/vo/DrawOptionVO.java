package sm.domain.sys.development.billconversion.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "目标单据可用的选单规则与来源")
public record DrawOptionVO(
        @Schema(description = "转换规则ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long ruleId,
        @Schema(description = "规则发布版本") int publishedVersion,
        @Schema(description = "已发布的规则名称") String name,
        @Schema(description = "规则编码") String number,
        @Schema(description = "源单据对象键") String sourceKey,
        @Schema(description = "源单据名称") String sourceName) {
}
