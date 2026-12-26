package sm.domain.sys.base.motto.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "箴言删除输入表单")
@Data
public class MottoDeleteForm {
    @Schema(description = "ID")
    @NotNull(message = "箴言ID不能为空")
    private Long id;
    @Schema(description = "读取箴言时的乐观锁版本号")
    @NotNull(message = "版本号不能为空")
    private Integer version;
}
