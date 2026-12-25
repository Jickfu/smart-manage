package sm.domain.workflow.process.flow.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "流程预演轨迹")
public class SimulationVO {
    @Schema(description = "经过的节点标识")
    private List<String> nodeIds;
    @Schema(description = "经过的连线标识")
    private List<String> edgeIds;
}
