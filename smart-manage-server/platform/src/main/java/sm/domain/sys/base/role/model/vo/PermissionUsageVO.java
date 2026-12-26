package sm.domain.sys.base.role.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.domain.sys.base.common.model.vo.ReferenceVO;

@Data
@Schema(description = "权限归属和引用")
public class PermissionUsageVO {
    @Schema(description = "权限名称")
    private String name;
    @Schema(description = "权限编码")
    private String number;
    @Schema(description = "应用名称")
    private String appName;
    @Schema(description = "功能名称")
    private String featureName;
    @Schema(description = "是否为管理员专属")
    private Boolean administratorOnly;
    @Schema(description = "引用该权限的角色")
    private List<ReferenceVO> roles;
    @Schema(description = "引用该权限的菜单")
    private List<Menu> menus;

    @Data
    @Schema(description = "菜单引用")
    public static class Menu {
        @Schema(description = "菜单编码")
        private String number;
        @Schema(description = "菜单名称")
        private String name;
        @Schema(description = "菜单是否启用")
        private Boolean enabled;
    }
}
