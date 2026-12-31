package sm.domain.sys.development.appsolution.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "确认安装应用方案")
public record SolutionInstallForm(
        @Schema(description = "方案 ZIP 的 Base64 编码，解码后不超过 2 MiB") String content,
        @Schema(description = "目标环境的预检计划摘要") String planId,
        @Schema(description = "安装请求唯一标识，重试时保持不变") String requestId,
        @Schema(description = "已明确确认首次创建未上线应用") Boolean createApplication) {
    public SolutionInstallForm(String content, String planId, String requestId) {
        this(content, planId, requestId, null);
    }
}
