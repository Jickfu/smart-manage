package sm.domain.sys.base.user.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/** 本人在组织切换弹框中可选的一项任职。 */
@Schema(description = "当前用户有效任职组织")
public record CurrentOrganizationVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "组织编码") String number,
        @Schema(description = "组织名称") String name,
        @Schema(description = "组织编码路径") String numberPath,
        @Schema(description = "组织名称路径") String namePath,
        @Schema(description = "任职岗位名称") String position,
        @Schema(description = "是否为会话当前组织") boolean current) {
}
