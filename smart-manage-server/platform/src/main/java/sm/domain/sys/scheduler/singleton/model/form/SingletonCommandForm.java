package sm.domain.sys.scheduler.singleton.model.form;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 常驻任务启停命令。 */
@Data
@Schema(description = "常驻任务启停命令")
public class SingletonCommandForm {
    @NotBlank
    @Size(max = 120)
    @Schema(description = "任务编码")
    private String number;
    @NotNull
    @Min(0)
    @Schema(description = "当前启停版本")
    private Integer version;
    @NotNull
    @Schema(description = "期望是否运行")
    private Boolean requested;
}
