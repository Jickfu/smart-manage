package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "办理任务信息")
public class TaskVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "流程实例标识")
    private Long instanceId;
    @Schema(description = "单据编号")
    private String number;
    @Schema(description = "来源单据标识")
    private Long businessId;
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "业务组织标识，方案为空时适用于全部组织")
    private Long orgId;
    @Schema(description = "节点标识")
    private String nodeId;
    @Schema(description = "节点名称")
    private String nodeName;
    @Schema(description = "节点类型")
    private String nodeType;
    @Schema(description = "申请人名称")
    private String applicantName;
    @Schema(description = "办理人标识，空表示无人")
    private Long assigneeId;
    @Schema(description = "办理人名称")
    private String assigneeName;
    @Schema(description = "运行、办理或投递状态")
    private String status;
    @Schema(description = "本轮意见或处理说明")
    private String opinion;
    @Schema(description = "是否同意，未投票时为空")
    private Boolean approved;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "修改时间")
    private LocalDateTime updateTime;
    @Schema(description = "乐观锁版本号")
    private Integer version;
}
