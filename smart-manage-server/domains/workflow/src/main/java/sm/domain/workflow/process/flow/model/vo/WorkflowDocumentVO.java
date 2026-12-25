package sm.domain.workflow.process.flow.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "流程轮次关联的来源单据")
public abstract class WorkflowDocumentVO {
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "来源单据标识")
    private Long businessId;
    @Schema(description = "提交时的单据编号")
    private String number;
    @Schema(description = "已变更且有权查看的当前单据编号")
    private String currentNumber;
}
