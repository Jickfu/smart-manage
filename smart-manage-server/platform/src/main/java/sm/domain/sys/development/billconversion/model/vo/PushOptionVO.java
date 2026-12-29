package sm.domain.sys.development.billconversion.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "可用的转换规则")
public record PushOptionVO(
        @Schema(description = "转换规则ID") @JsonFormat(shape = JsonFormat.Shape.STRING) long ruleId,
        @Schema(description = "规则发布版本") int publishedVersion,
        @Schema(description = "规则名称") String name,
        @Schema(description = "目标对象键") String targetKey,
        @Schema(description = "目标单据名称") String targetName,
        @Schema(description = "是否允许重复下推") boolean allowRepeat,
        @Schema(description = "是否配置保存时累计反写") boolean hasWriteback) {

}
