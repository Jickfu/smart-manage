package sm.domain.sys.development.report.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.report.contract.ReportDefinition;

@Schema(description = "报表设计及版本")
public record ReportDesignVO(
        @Schema(description = "报表记录标识") @JsonFormat(shape = JsonFormat.Shape.STRING) long id,
        @Schema(description = "当前并发版本") int version,
        @Schema(description = "发布版本，零表示尚未发布") int publishedVersion,
        @Schema(description = "是否有未发布的修改") boolean changed,
        @Schema(description = "设计内容") ReportDefinition definition,
        @Schema(description = "查看详情时用于草稿比较和恢复的正式版") ReportDefinition released) {
}
