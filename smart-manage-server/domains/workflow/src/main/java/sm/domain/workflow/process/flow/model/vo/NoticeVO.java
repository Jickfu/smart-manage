package sm.domain.workflow.process.flow.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "工作流消息投递状态")
public class NoticeVO extends WorkflowDocumentVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "流程实例标识")
    private Long instanceId;
    @Schema(description = "关联任务标识")
    private Long taskId;
    @Schema(description = "收件人标识")
    private Long recipientId;
    @Schema(description = "收件人名称")
    private String recipientName;
    @Schema(description = "运行、办理或投递状态")
    private String status;
    @Schema(description = "已尝试投递次数")
    private Integer attempts;
    @Schema(description = "下次投递时间")
    private LocalDateTime nextTime;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "乐观锁版本号")
    private Integer version;
}
