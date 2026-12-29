package sm.domain.sys.development.billconversion.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "规则列表和路线")
public record ConversionPageVO(
        @Schema(description = "符合条件的记录数") long total,
        @Schema(description = "当前页规则摘要") List<ConversionVO> records,
        @Schema(description = "全部源目标对象对") List<Route> routes) {
    @Schema(description = "转换路线")
    public record Route(@Schema(description = "源对象业务键") String sourceKey, @Schema(description = "目标对象业务键") String targetKey) {
    }
}
