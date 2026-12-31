package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按工作台资源和本地版本进行结构比较")
public record WorkspaceCompareForm(
        @Valid @NotNull @Schema(description = "原资源身份，仍按所属模块详情权限校验") WorkspaceRelationForm resource,
        @Size(max = 26) @Schema(description = "基线发布号或 DRAFT，默认最近发布，首次发布前基线为空") String baseline,
        @Size(max = 26) @Schema(description = "目标发布号或 DRAFT，默认已保存草稿") String candidate) {
}
