package sm.domain.workflow.process.flow.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 审批实例。 */
@Data
@TableName("t_workflow_instance")
public class InstanceEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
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
     * 申请人标识
     */
    private Long applicantId;
    /**
     * 申请人名称
     */
    private String applicantName;
    /**
     * 实际提交人标识
     */
    private Long submitterId;
    /**
     * 提交轮次
     */
    private Integer round;
    /**
     * 流程定义标识
     */
    private Long definitionId;
    /**
     * 不可变发布版本标识
     */
    private Long releaseId;
    /**
     * 流程名称
     */
    private String definitionName;
    /**
     * 发布版本号，零表示尚未发布
     */
    private Integer publishedVersion;
    /**
     * 命中方案标识
     */
    private Long bindingId;
    /**
     * 启动时适用的方案及条件 JSON
     */
    private String bindingRevision;
    /**
     * 运行、办理或投递状态
     */
    private String status;
    /**
     * 通过、驳回、撤回或终止结果
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String outcome;
    /**
     * 活动节点标识
     */
    private String currentNodeId;
    /**
     * 活动节点名称
     */
    private String currentNodeName;
    /**
     * 挂起或干预原因
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String reason;
    /**
     * 业务方冻结的本轮材料 JSON
     */
    private String snapshot;
    /**
     * 当前变量值 JSON
     */
    private String variables;
    /**
     * 请求唯一标识
     */
    private String requestId;
    /**
     * 请求意图摘要
     */
    private String digest;
    /**
     * 等待自动推进的工作类型
     */
    private String pending;
    /**
     * 后台脚本计算领取到期时间，空值表示当前没有领取者
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime scriptClaimUntil;
    /**
     * 最近一次实际触发人标识
     */
    private Long triggerId;
    /**
     * 下游业务回执
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String receipt;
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
