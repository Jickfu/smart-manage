package sm.domain.workflow.process.flow.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 流转事件。 */
@Data
@TableName("t_workflow_event")
public class EventEntity {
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
     * 来源业务标识
     */
    private String businessType;
    /**
     * 来源单据标识
     */
    private Long businessId;
    /**
     * 提交时的单据编号
     */
    private String number;
    /**
     * 业务组织标识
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
     * 办理或操作人标识
     */
    private Long actorId;
    /**
     * 办理或操作人姓名
     */
    private String actorName;
    /**
     * 操作类型
     */
    private String action;
    /**
     * 本轮意见或处理说明
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String opinion;
    /**
     * 实际命中的连线标识
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String edgeId;
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
