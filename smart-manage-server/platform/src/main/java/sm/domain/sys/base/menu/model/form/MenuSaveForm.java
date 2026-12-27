package sm.domain.sys.base.menu.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.menu.model.enums.ExternalOpenModeEnum;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;

/**
 * @author Chekfu
 */
@Data
@Schema(description = "菜单保存")
public class MenuSaveForm {
    @Schema(description = "ID")
    private Long id;

    @Schema(description = "乐观锁版本，编辑时必填")
    private Integer version;

    @NotBlank(message = "编码不能为空")
    @Size(max = 255, message = "编码长度不能超过255个字符")
    @Pattern(regexp = "^[a-z][a-z0-9]*(?:_[a-z0-9]+)*$", message = "编码必须为小写字母、数字和下划线，且以小写字母开头")
    @Schema(description = "编码：小写字母、数字和下划线组成，以下划线分隔单词")
    private String number;

    @NotBlank(message = "名称不能为空")
    @Size(max = 255, message = "名称长度不能超过255个字符")
    @Schema(description = "名称")
    private String name;

    @NotNull(message = "类型不能为空")
    @Schema(description = "菜单层级")
    private MenuLevelEnum level;

    @Schema(description = "父级 id")
    private Long parentId;

    @NotNull(message = "应用不能为空")
    @Schema(description = "应用 id")
    private Long appId;

    @Schema(description = "功能 id，页面菜单必填；应用分组菜单可为空")
    private Long featureId;

    @NotNull(message = "入口权限不能为空")
    @Schema(description = "入口权限ID，分组选应用级权限，页面选所属功能权限")
    private Long permissionId;

    @Schema(description = "路径")
    @Size(max = 512, message = "路径长度不能超过512个字符")
    private String path;

    @Schema(description = "组件")
    @Size(max = 512, message = "组件长度不能超过512个字符")
    private String component;

    @Schema(description = "页面目标类型：INTERNAL_PAGE=内部页面，EXTERNAL_LINK=外部链接")
    private MenuTargetTypeEnum targetType;

    @Schema(description = "外部链接地址，仅支持绝对 HTTP/HTTPS URL")
    @Size(max = 2048, message = "外部链接长度不能超过2048个字符")
    private String externalUrl;

    @Schema(description = "外链打开方式：NEW_TAB=新浏览器标签页，IFRAME=工作台内嵌页")
    private ExternalOpenModeEnum externalOpenMode;

    @Schema(description = "图标")
    @Size(max = 255, message = "图标长度不能超过255个字符")
    private String icon;

    @Schema(description = "描述")
    @Size(max = 512, message = "描述长度不能超过512个字符")
    private String description;

    @Schema(description = "排序")
    private Integer sort;

}
