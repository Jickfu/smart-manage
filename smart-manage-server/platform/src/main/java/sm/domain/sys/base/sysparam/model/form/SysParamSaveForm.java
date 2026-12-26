package sm.domain.sys.base.sysparam.model.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 系统参数保存表单
 *
 * @author Chekfu
 */
@Data
@Schema(description = "系统参数保存表单")
public class SysParamSaveForm {

    @Schema(description = "ID")
    private Long id;

    @Schema(description = "乐观锁版本号，修改时必传")
    private Integer version;

    @NotBlank(message = "参数编码不能为空")
    @Size(max = 100, message = "参数编码不能超过100个字符")
    @Schema(description = "参数编码")
    private String number;

    @NotBlank(message = "参数名称不能为空")
    @Size(max = 200, message = "参数名称不能超过200个字符")
    @Schema(description = "参数名称")
    private String name;

    @Schema(description = "系统参数值，具体格式由所属参数定义")
    private String value;

    @Size(max = 500, message = "描述不能超过500个字符")
    @Schema(description = "描述")
    private String description;

    @Schema(description = "所属功能ID，留空表示全局参数")
    private Long featureId;
}
