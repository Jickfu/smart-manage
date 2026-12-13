package sm.domain.sys.monitor.slowsql.model.form;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "慢 SQL目标输入表单")
@Data
public class SlowSqlTargetForm {
    @Schema(description = "应用实例唯一标识")
    @NotBlank(message = "实例 ID 不能为空")
    private String instanceId;

    @Schema(description = "目标实例本次启动的标识")
    @NotNull(message = "实例启动标识不能为空")
    private UUID startupId;
}
