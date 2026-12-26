package sm.domain.sys.base.role.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "角色数据权限分配输入表单")
@Data
public class RoleDataScopeAssignForm {
    @Schema(description = "角色ID")
    @NotNull
    private Long roleId;
    @Schema(description = "编辑时角色是否为全局默认角色，用于复核影响范围")
    @NotNull
    private Boolean expectedDefaultRole;
    @Schema(description = "乐观锁版本号；修改已有记录时须提交读取到的版本")
    @NotNull
    private Integer version;
    @Schema(description = "默认数据权限范围，可选 ALL、ORG_AND_CHILDREN、ORG、SELF，自定义组织仅用于资源或操作规则")
    @NotNull
    @Pattern(regexp = "ALL|ORG_AND_CHILDREN|ORG|SELF")
    private String defaultDataScope;
    @Schema(description = "资源级数据权限规则列表")
    @NotNull
    @Valid
    private List<@NotNull RoleDataScopeRuleForm> rules = List.of();
}
