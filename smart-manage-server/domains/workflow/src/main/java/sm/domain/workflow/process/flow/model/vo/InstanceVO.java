package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data

@Schema(description = "审批实例信息")
public class InstanceVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "来源业务标识")
    private String businessType;
    @Schema(description = "来源单据标识")
    private Long businessId;
    @Schema(description = "单据编号")
    private String number;
    @Schema(description = "业务组织标识，方案为空时适用于全部组织")
    private Long orgId;
    @Schema(description = "申请人标识")
    private Long applicantId;
    @Schema(description = "申请人名称")
    private String applicantName;
    @Schema(description = "实际提交人标识")
    private Long submitterId;
    @Schema(description = "提交轮次")
    private Integer round;
    @Schema(description = "流程定义标识")
    private Long definitionId;
    @Schema(description = "不可变发布版本标识")
    private Long releaseId;
    @Schema(description = "流程名称")
    private String definitionName;
    @Schema(description = "发布版本号，零表示尚未发布")
    private Integer publishedVersion;
    @Schema(description = "命中方案标识")
    private Long bindingId;
    @Schema(description = "运行、办理或投递状态")
    private String status;
    @Schema(description = "通过、驳回、撤回或终止结果")
    private String outcome;
    @Schema(description = "活动节点标识")
    private String currentNodeId;
    @Schema(description = "活动节点名称")
    private String currentNodeName;
    @Schema(description = "挂起或干预原因")
    private String reason;
    @Schema(description = "下游业务回执")
    private String receipt;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "修改时间")
    private LocalDateTime updateTime;
    @Schema(description = "乐观锁版本号")
    private Integer version;
}
