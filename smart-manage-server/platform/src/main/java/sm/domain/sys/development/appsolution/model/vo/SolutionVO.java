package sm.domain.sys.development.appsolution.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用方案摘要")
public record SolutionVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "草稿并发版本") Integer version,
        @Schema(description = "不可变方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "领域与应用编码，以点分隔") String application,
        @Schema(description = "最新发布版本号，未发布时为空") String latest,
        @Schema(description = "最后修改时间") LocalDateTime updateTime) {
}
