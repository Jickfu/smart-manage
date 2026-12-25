package sm.domain.workflow.process.flow.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "流程图及审批记录")
public class InstanceDetailVO extends InstanceVO {
    @Schema(description = "含节点、连线、变量及布局的流程图 JSON")
    private String model;
    @Schema(description = "本轮事件明细")
    private List<EventVO> logs;
    @Schema(description = "本轮审批席位")
    private List<TaskVO> tasks;
    @Schema(description = "我的待办标识")
    private Long myTaskId;
    @Schema(description = "申请人当前是否可以撤回")
    private Boolean canWithdraw;
}
