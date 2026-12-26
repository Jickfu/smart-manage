package sm.domain.sys.base.permission.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "权限归属候选分页查询")
public class PermissionOwnerForm extends PageForm {
    @Schema(description = "领域 ID")
    private Long domainId;
    @Schema(description = "应用 ID")
    private Long appId;
    @Schema(description = "匹配应用编码、名称、功能键或名称的关键词")
    private String keyword;
}
