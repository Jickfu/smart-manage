package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "流转事件信息")
public class EventVO extends WorkflowDocumentVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "流程实例标识")
    private Long instanceId;
    @Schema(description = "业务组织标识")
    private Long orgId;
    @Schema(description = "节点标识")
    private String nodeId;
    @Schema(description = "节点名称")
    private String nodeName;
    @Schema(description = "办理或操作人标识")
    private Long actorId;
    @Schema(description = "办理或操作人姓名")
    private String actorName;
    @Schema(description = "操作类型")
    private String action;
    @Schema(description = "本轮意见或处理说明")
    private String opinion;
    @Schema(description = "实际命中的连线标识")
    private String edgeId;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "乐观锁版本号")
    private Integer version;
}
