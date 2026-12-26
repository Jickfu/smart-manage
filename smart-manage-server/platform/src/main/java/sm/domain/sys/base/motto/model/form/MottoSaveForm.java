package sm.domain.sys.base.motto.model.form;

import jakarta.validation.constraints.NotBlank;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "箴言保存输入表单")
@Data
public class MottoSaveForm {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "乐观锁版本号，修改已有箴言时须提交读取到的版本")
    private Integer version;
    @Schema(description = "展示时段，上午 MORNING、中午 NOON、下午 AFTERNOON、晚上 EVENING")
    @NotBlank(message = "请选择展示时段")
    private String period;
    @Schema(description = "箴言正文，去除首尾空白后限 1 至 100 个字符")
    @NotBlank(message = "请输入箴言正文")
    private String content;
}
