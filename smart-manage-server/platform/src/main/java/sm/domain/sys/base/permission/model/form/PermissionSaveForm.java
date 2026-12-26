package sm.domain.sys.base.permission.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * @author Chekfu
 */
@Data
@Schema(description = "权限保存")
public class PermissionSaveForm {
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
    @Pattern(regexp = "[^*,\\s]+", message = "权限编码不能含通配符、逗号或空白字符")
    @Schema(description = "权限编码，创建后不可修改")
    private String number;

    @Schema(description = "功能级权限必填的功能ID，与应用ID二选一")
    private Long featureId;

    @Schema(description = "应用级权限必填的应用ID，与功能ID二选一")
    private Long appId;
}
