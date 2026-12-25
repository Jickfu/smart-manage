package sm.domain.workflow.process.flow.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 办理任务。 */
@Data
@TableName("t_workflow_task")
public class TaskEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 流程实例标识
     */
    private Long instanceId;
    /**
     * 单据编号
     */
    private String number;
    /**
     * 来源单据标识
     */
    private Long businessId;
    /**
     * 来源业务标识
     */
    private String businessType;
    /**
     * 业务组织标识，方案为空时适用于全部组织
     */
    private Long orgId;
    /**
     * 节点标识
     */
    private String nodeId;
    /**
     * 节点名称
     */
    private String nodeName;
    /**
     * 节点类型
     */
    private String nodeType;
    /**
     * 申请人名称
     */
    private String applicantName;
    /**
     * 办理人标识，空表示无人
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long assigneeId;
    /**
     * 办理人名称
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String assigneeName;
    /**
     * 运行、办理或投递状态
     */
    private String status;
    /**
     * 本轮意见或处理说明
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String opinion;
    /**
     * 是否同意，未投票时为空
     */
    private Boolean approved;
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    /**
     * 修改时间
     */
    private LocalDateTime updateTime;
    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
