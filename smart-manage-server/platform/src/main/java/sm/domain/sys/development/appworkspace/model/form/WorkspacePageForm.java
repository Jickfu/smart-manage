package sm.domain.sys.development.appworkspace.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import sm.system.form.PageForm;

@Getter
@Setter
@Schema(description = "按应用查询开发资源")
public class WorkspacePageForm extends PageForm {
    @NotBlank
    @Schema(description = "领域与应用编码，以点分隔")
    private String application;
    @NotBlank
    @Schema(description = "资源类型 BILL、RULE、FLOW、REPORT、SOLUTION")
    private String kind;
    @Schema(description = "只筛选指定业务对象种类，取值 BILL 或 MASTER_DATA")
    private String objectKind;
    @Schema(description = "只查询该分组的直接成员")
    private Long groupId;
    @Schema(description = "仅查询尚未分组的资源")
    private boolean ungrouped;
    @Size(max = 160)
    @Schema(description = "名称或编码关键字")
    private String keyword;
    @Size(max = 160)
    @Schema(description = "从关联项返回目录时精确定位的本地资源标识")
    private String resourceId;
}
