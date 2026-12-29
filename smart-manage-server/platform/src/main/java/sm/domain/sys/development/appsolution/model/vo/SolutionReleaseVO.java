package sm.domain.sys.development.appsolution.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "应用方案发布版本")
public record SolutionReleaseVO(
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "版本说明") String description,
        @Schema(description = "制品内容摘要") String digest,
        @Schema(description = "创建时间") LocalDateTime createTime) {
}
