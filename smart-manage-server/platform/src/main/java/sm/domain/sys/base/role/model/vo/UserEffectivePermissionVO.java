package sm.domain.sys.base.role.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "组织下的有效权限与来源")
public class UserEffectivePermissionVO {
    @Schema(description = "用户姓名")
    private String name;
    @Schema(description = "账号是否启用")
    private Boolean enabled;
    @Schema(description = "内置管理员")
    private Boolean administrator;
    @Schema(description = "当前查询组织")
    private Long orgId;
    @Schema(description = "全部任职")
    private List<Assignment> assignments;
    @Schema(description = "角色及来源")
    private List<RoleSource> roles;
    @Schema(description = "生效的功能权限")
    private List<Permission> permissions;
    @Schema(description = "生效角色的范围规则")
    private List<Scope> scopes;
    @Schema(description = "已登记的资源和数据范围操作，包含停用资源")
    private List<Resource> scopeResources = List.of();

    @Schema(description = "可解释数据范围的资源")
    public record Resource(
            @Schema(description = "稳定资源类型") String resourceType,
            @Schema(description = "资源显示名") String name,
            @Schema(description = "资源是否可运行") boolean enabled,
            @Schema(description = "按角色控制的操作") List<String> actions) {
    }

    @Data
    @Schema(description = "可核对的任职")
    public static class Assignment {
        @Schema(description = "组织ID")
        private Long orgId;
        @Schema(description = "组织全名")
        private String orgName;
        @Schema(description = "主职标识")
        private Boolean primaryAssignment;
        @Schema(description = "组织是否启用")
        private Boolean enabled;
        @Schema(description = "组织是否封存")
        private Boolean archived;
    }

    @Data
    @Schema(description = "角色授权来源")
    public static class RoleSource {
        @Schema(description = "ID")
        private Long id;
        @Schema(description = "角色名称")
        private String name;
        @Schema(description = "角色编码")
        private String number;
        @Schema(description = "手工分配")
        private Boolean manual;
        @Schema(description = "默认继承")
        private Boolean inherited;
        @Schema(description = "是否生效")
        private Boolean effective;
        @Schema(description = "角色默认数据范围")
        private String defaultScope;
    }

    @Data
    @Schema(description = "功能权限及来源")
    public static class Permission {
        @Schema(description = "ID")
        private Long id;
        @Schema(description = "权限名称")
        private String name;
        @Schema(description = "权限编码")
        private String number;
        @Schema(description = "应用名称")
        private String appName;
        @Schema(description = "功能名称")
        private String featureName;
        @Schema(description = "授权角色")
        private String roleNames;
    }

    @Data
    @Schema(description = "角色的范围覆盖规则")
    public static class Scope {
        @Schema(description = "角色ID")
        private Long roleId;
        @Schema(description = "资源类型")
        private String resourceType;
        @Schema(description = "操作编码")
        private String action;
        @Schema(description = "范围类型")
        private String scopeType;
        @Schema(description = "指定组织全名")
        private String orgNames;
    }
}
