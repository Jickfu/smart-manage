package sm.domain.sys.scheduler.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 定时任务状态变更及删除命令。
 */
@Data
@Schema(description = "定时任务命令表单")
public class JobCommandForm {

    @Schema(description = "ID")
    @NotNull(message = "任务ID不能为空")
    private Long id;

    @Schema(description = "乐观锁版本号；修改已有记录时须提交读取到的版本")
    @NotNull(message = "乐观锁版本号不能为空")
    private Integer version;
}
