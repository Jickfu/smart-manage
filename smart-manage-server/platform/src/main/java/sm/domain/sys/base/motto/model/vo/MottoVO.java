package sm.domain.sys.base.motto.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "箴言管理输出模型")
@Data
public class MottoVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "乐观锁版本号")
    private Integer version;
    @Schema(description = "展示时段，上午 MORNING、中午 NOON、下午 AFTERNOON、晚上 EVENING")
    private String period;
    @Schema(description = "箴言正文")
    private String content;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}
