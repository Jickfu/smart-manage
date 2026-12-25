package sm.domain.workflow.process.flow.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "审批方案模拟匹配")
public class BindingPreviewVO {
    @Schema(description = "是否匹配唯一方案")
    private boolean matched;
    @Schema(description = "匹配结果说明")
    private String reason;
    @Schema(description = "可见范围内的匹配方案")
    private BindingVO binding;
}
