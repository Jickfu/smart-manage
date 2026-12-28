package sm.domain.workflow.process.flow.model.form;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "模拟执行参数")
public class SimulationForm {
    @Schema(description = "已绑定隐藏单据的流程定义 ID")
    private Long definitionId;
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "含节点、连线、变量及布局的流程图 JSON")
    private String model;
    @Schema(description = "试算使用的字段与变量值")
    private Map<String, String> variables;
    @Schema(description = "单节点试算的脚本节点标识")
    private String nodeId;
    @Schema(description = "模拟选择方案的单据所属组织")
    private Long orgId;
}
