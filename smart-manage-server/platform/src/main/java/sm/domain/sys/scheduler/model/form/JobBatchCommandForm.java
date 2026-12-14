package sm.domain.sys.scheduler.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 定时任务批量状态命令。
 */
@Data
@Schema(description = "定时任务批量命令表单")
public class JobBatchCommandForm {
    public static final int MAX_SIZE = 100;

    @Schema(description = "待执行命令的任务 ID 和版本列表")
    @NotEmpty(message = "任务列表不能为空")
    @Size(max = MAX_SIZE, message = "单次最多操作{max}个任务")
    private List<@Valid @NotNull(message = "任务不能为空") JobCommandForm> jobs;
}
