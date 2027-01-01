package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "检查应用投用条件，人员与任职组织同时指定或同时省略")
public record WorkspaceReadinessForm(
        @NotBlank @Size(max = 81) @Schema(description = "领域与应用编码") String application,
        @Size(max = 120) @Schema(description = "设计对象键或报表键，应用配置及首页可省略") String objectKey,
        @NotNull @Schema(description = "检查场景") Scenario scenario,
        @Positive @Schema(description = "选中用户ID") Long userId,
        @Positive @Schema(description = "用户任职组织ID") Long orgId) {
    public enum Scenario {
        CONFIG, READ, CREATE, SUBMIT, PUSH, EDIT, DELETE, REPORT, DRILL, HOME
    }
}
