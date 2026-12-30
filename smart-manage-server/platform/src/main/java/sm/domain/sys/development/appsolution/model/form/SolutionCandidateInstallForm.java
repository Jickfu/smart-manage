package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按已核准的目标候选安装并切换审批")
public record SolutionCandidateInstallForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "候选并发版本") Integer version,
        @Schema(description = "已核准的目标依赖与设置摘要") String reviewId,
        @Schema(description = "安装请求唯一标识") String requestId) {
}
