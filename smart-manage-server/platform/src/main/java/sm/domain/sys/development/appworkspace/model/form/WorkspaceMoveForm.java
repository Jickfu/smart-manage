package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "在同一应用内调整开发资源的归属")
public record WorkspaceMoveForm(
        @Schema(description = "领域与应用编码，以点分隔") @NotBlank String application,
        @Schema(description = "资源类型，支持 BILL、RULE、FLOW、REPORT、SOLUTION") @NotBlank String kind,
        @Schema(description = "资源本地标识，代码对象使用 CODE: 加对象键") @NotBlank @Size(max = 160) String resourceId,
        @Schema(description = "操作前看到的分组标识，未分组时为空") Long expectedGroupId,
        @Schema(description = "目标分组标识，移出分组时为空") Long groupId) {
}
