package sm.domain.sys.base.menu.model.form;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "菜单编辑引用候选分页查询")
public class MenuOptionForm extends PageForm {
    @Schema(description = "按编码或名称模糊匹配")
    private String keyword;

    @Schema(description = "所属应用ID，选择功能、权限或父分组时必填")
    private Long appId;

    @Schema(description = "所属功能ID，选择页面入口权限时必填")
    private Long featureId;

    @Schema(description = "选择应用级入口权限时传 true，此时不能指定功能")
    private Boolean appLevel;

    @Schema(description = "选择父分组时排除当前菜单ID")
    private Long excludeId;
}
