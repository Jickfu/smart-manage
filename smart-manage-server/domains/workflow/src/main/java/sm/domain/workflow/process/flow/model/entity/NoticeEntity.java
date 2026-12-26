package sm.domain.workflow.process.flow.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 站内消息投递记录。 */
@Data
@TableName("t_workflow_notice")
public class NoticeEntity {
    /**
     * 所属组织
     */
    private Long orgId;
    /**
     * 提交时的单据编号
     */
    private String number;
    /**
     * 收件人名称
     */
    private String recipientName;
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
     * 关联任务标识
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long taskId;
    /**
     * 收件人标识
     */
    private Long recipientId;
    /**
     * 纯文本通知内容
     */
    private String message;
    /**
     * 运行、办理或投递状态
     */
    private String status;
    /**
     * 已尝试投递次数
     */
    private Integer attempts;
    /**
     * 下次投递时间
     */
    private LocalDateTime nextTime;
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
