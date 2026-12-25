package sm.domain.workflow.process.flow.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 流程命令回执。 */
@Data
@TableName("t_workflow_command")
public class CommandEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 办理或操作人标识
     */
    private Long actorId;
    /**
     * 请求唯一标识
     */
    private String requestId;
    /**
     * 请求意图摘要
     */
    private String digest;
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
