package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.system.workflow.WorkflowReview.Settings;

@Schema(description = "目标环境候选设置")
public record SolutionReviewForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "候选并发版本") Integer version,
        @Schema(description = "新建候选时提供的方案 ZIP 的 Base64 编码") String content,
        @Schema(description = "待核对的本地映射和适用范围") Settings settings) {
}
