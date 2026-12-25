package sm.domain.workflow.process.flow.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 不可变发布版本 */
@Data
@TableName("t_workflow_release")
public class ReleaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 流程定义标识
     */
    private Long definitionId;
    /**
     * 流程编码
     */
    private String code;
    /**
     * 名称
     */
    private String name;
    /**
     * 来源业务标识
     */
    private String businessType;
    /**
     * 含节点、连线、变量及布局的流程图 JSON
     */
    private String model;
    /**
     * 发布版本号，零表示尚未发布
     */
    private Integer publishedVersion;
    /**
     * 创建者标识
     */
    private Long creatorId;
    /**
     * 受限流程的自动执行授权，普通流程为空
     */
    private Boolean automationAuthorized;
    /**
     * 最近一次授权或收回的操作者
     */
    private Long authorizationUserId;
    /**
     * 最近一次授权变更时间
     */
    private LocalDateTime authorizationTime;
    /**
     * 授权说明
     */
    private String authorizationReason;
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
