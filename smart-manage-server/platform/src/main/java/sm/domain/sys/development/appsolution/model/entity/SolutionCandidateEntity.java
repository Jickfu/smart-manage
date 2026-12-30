package sm.domain.sys.development.appsolution.model.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Getter;
import lombok.Setter;

import sm.system.entity.BaseEntity;

/**
 * 独立于正式流程与安装基线的目标端候选
 */
@Getter
@Setter
@TableName("t_sys_app_solution_candidate")
public class SolutionCandidateEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 候选并发版本
     */
    @Version
    private Integer version;
    /**
     * 方案编码
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String number;
    /**
     * 方案名称
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String name;
    /**
     * 来源方案版本
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String release;
    /**
     * 所属领域和应用编码
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String application;
    /**
     * 来源方案跨环境身份
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String lineage;
    /**
     * 不可变制品摘要
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String digest;
    /**
     * 候选状态，草稿、已核准、已安装或已放弃，核准有效性以复算为准
     */
    private String status;
    /**
     * 已安装候选对应的执行请求号
     */
    private String requestId;
    /**
     * 核准人标识
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long reviewerId;
    /**
     * 核准时间
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime reviewTime;
    /**
     * 原始流程方案包
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private byte[] content;
    /**
     * 本地映射、拟启用方案、试算和自动执行授权意图
     */
    private String settings;
    /**
     * 核准时的制品、映射和环境依赖摘要
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String reviewId;
}
