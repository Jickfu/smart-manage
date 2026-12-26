package sm.domain.sys.base.motto.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 统计所有箴言，便于管理员发现尚未配置的时段。 */
@Data
@Schema(description = "箴言分时段数量")
public class MottoPeriodCountVO {
    @Schema(description = "时段编码")
    private String period;
    @Schema(description = "箴言数量")
    private Integer total;
}
