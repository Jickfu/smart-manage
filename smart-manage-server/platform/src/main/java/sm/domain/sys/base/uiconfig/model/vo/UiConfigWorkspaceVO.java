package sm.domain.sys.base.uiconfig.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/** 工作台只读取水印规则，当前用户信息由本次登录会话提供。 */
@Schema(description = "工作台品牌与水印配置")
public record UiConfigWorkspaceVO(
        @Schema(description = "页面标题") String pageTitle,
        @Schema(description = "系统名称") String systemName,
        @Schema(description = "工作台顶部标识地址") String headerLogo,
        @Schema(description = "是否开启水印") Boolean watermarkEnabled,
        @Schema(description = "水印固定内容") String watermarkContent,
        @Schema(description = "水印是否显示姓名") Boolean watermarkShowName,
        @Schema(description = "水印是否显示脱敏手机号") Boolean watermarkShowPhone,
        @Schema(description = "水印是否显示脱敏邮箱") Boolean watermarkShowEmail,
        @Schema(description = "水印是否显示工号") Boolean watermarkShowNumber,
        @Schema(description = "水印是否显示顶层组织") Boolean watermarkShowRootOrg,
        @Schema(description = "水平间距（像素）") Integer watermarkGapX,
        @Schema(description = "垂直间距（像素）") Integer watermarkGapY,
        @Schema(description = "水印字号（像素）") Integer watermarkFontSize) {
}
