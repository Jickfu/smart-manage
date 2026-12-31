package sm.domain.sys.base.app.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "应用管理-保存")
public class AppSaveForm {
    @Schema(description = "ID")
    private Long id;

    @Schema(description = "乐观锁版本号，修改时必传")
    private Integer version;

    @NotBlank(message = "名称不能为空")
    @Size(max = 255, message = "名称不能超过255个字符")
    @Schema(description = "名称")
    private String name;

    @NotBlank(message = "编码不能为空")
    @Size(max = 255, message = "编码不能超过255个字符")
    @Schema(description = "应用编码，创建后不可修改")
    private String number;

    @Schema(description = "图标")
    @Size(max = 255, message = "图标不能超过255个字符")
    private String icon;

    @Schema(description = "图标颜色（SVG fill）")
    @Size(max = 32, message = "图标颜色不能超过32个字符")
    private String iconColor;

    @Schema(description = "排序")
    private Integer seq;

    @Schema(description = "描述")
    @Size(max = 255, message = "描述不能超过255个字符")
    private String description;

    @NotNull(message = "domainId 不能为空")
    @Schema(description = "领域 id")
    private Long domainId;

}
