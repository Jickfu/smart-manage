package sm.domain.sys.development.billconversion.model.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/** 正式下推的幂等凭证和单据关联，目标删除后保留。 */
@Data
@TableName("t_sys_bill_push")
public class BillPushEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 组织ID
     */
    private Long orgId;
    /**
     * 发起人ID
     */
    private Long createUser;
    /**
     * 重试使用的请求UUID
     */
    private String requestId;
    /**
     * 自动下推所属流程轮次ID
     */
    private Long workflowInstanceId;
    /**
     * 多单下推目标组ID
     */
    private Long batchGroupId;
    /**
     * 转换规则ID
     */
    private Long ruleId;
    /**
     * 转换规则发布版本
     */
    private Integer publishedVersion;
    /**
     * 源对象业务键
     */
    private String sourceKey;
    /**
     * 源单ID
     */
    private Long sourceId;
    /**
     * 下推前的源单版本
     */
    private Integer sourceVersion;
    /**
     * 本次业务日期
     */
    private LocalDate businessDate;
    /**
     * 目标对象业务键
     */
    private String targetKey;
    /**
     * 目标单ID
     */
    private Long targetId;
    /**
     * 生成时的目标单号
     */
    private String targetNumber;
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    /**
     * 目标删除时间
     */
    private LocalDateTime deletedAt;
    /**
     * 删除人ID
     */
    private Long deletedBy;
    /**
     * 关联的并发版本
     */
    @Version
    private Integer version;
}
