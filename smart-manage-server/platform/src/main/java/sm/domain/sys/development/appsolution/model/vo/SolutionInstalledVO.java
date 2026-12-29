package sm.domain.sys.development.appsolution.model.vo;

import java.time.LocalDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "已安装应用方案")
public record SolutionInstalledVO(
        @Schema(description = "不可变方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "领域与应用编码，以点分隔") String application,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "制品内容摘要") String digest,
        @Schema(description = "最后修改时间") LocalDateTime updateTime,
        @Schema(description = "成员变更计划") List<SolutionStepVO> items) {
}
