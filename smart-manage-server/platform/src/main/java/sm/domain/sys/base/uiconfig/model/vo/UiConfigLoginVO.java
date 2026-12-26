package sm.domain.sys.base.uiconfig.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/** 匿名登录页仅使用品牌展示字段，水印与管理数据均不公开。 */
@Schema(description = "登录页品牌配置")
public record UiConfigLoginVO(
        @Schema(description = "页面标题") String pageTitle,
        @Schema(description = "系统名称") String systemName,
        @Schema(description = "登录页宣传图地址") String loginBanner,
        @Schema(description = "登录页标识地址") String loginLogo) {
}
