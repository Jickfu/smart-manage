package sm.domain.sys.base.role.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.system.response.PageData;

@Data
@Schema(description = "角色成员和来源统计")
public class RoleMembersVO {
    @Schema(description = "角色名称")
    private String name;
    @Schema(description = "是否为默认角色")
    private Boolean defaultRole;
    @Schema(description = "手工分配人数")
    private Long manualCount;
    @Schema(description = "生效的默认继承人数")
    private Long inheritedCount;
    @Schema(description = "角色成员分组织记录")
    private PageData<Member> page;

    @Data
    @Schema(description = "成员及任职状态")
    public static class Member {
        @Schema(description = "用户ID")
        private Long userId;
        @Schema(description = "用户姓名")
        private String name;
        @Schema(description = "用户名")
        private String username;
        @Schema(description = "任职组织ID")
        private Long orgId;
        @Schema(description = "组织长名称")
        private String orgName;
        @Schema(description = "手工分配")
        private Boolean manual;
        @Schema(description = "默认继承")
        private Boolean inherited;
        @Schema(description = "账号启用")
        private Boolean enabled;
        @Schema(description = "组织启用")
        private Boolean orgEnabled;
        @Schema(description = "组织封存")
        private Boolean archived;
        @Schema(description = "管理员独立授权")
        private Boolean administrator;
    }
}
