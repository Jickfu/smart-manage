package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "明确核准已保存候选")
public record SolutionApproveForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "候选并发版本") Integer version,
        @Schema(description = "已核对的依赖与审核配置摘要") String reviewId,
        @Schema(description = "已明确确认首次创建应用并随审批切换上线") Boolean createAndActivate) {
    public SolutionApproveForm(Long id, Integer version, String reviewId) {
        this(id, version, reviewId, null);
    }
}
