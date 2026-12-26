package sm.domain.sys.base.role.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@lombok.EqualsAndHashCode(callSuper = true)
@Schema(description = "角色成员分页查询")
public class RoleMemberForm extends sm.system.form.PageForm {
    @jakarta.validation.constraints.NotNull(message = "角色ID不能为空")
    @Schema(description = "角色ID")
    private Long roleId;
    @Schema(description = "姓名、账号或组织关键字")
    private String keyword;
    @Schema(description = "来源筛选")
    private Source source;

    public enum Source {
        MANUAL, INHERITED
    }
}
