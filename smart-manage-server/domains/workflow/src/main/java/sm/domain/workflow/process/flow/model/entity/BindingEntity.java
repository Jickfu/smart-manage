package sm.domain.workflow.process.flow.model.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/** 组织流程方案。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_workflow_binding")
public class BindingEntity extends BaseEntity {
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
     * 不可变发布版本标识
     */
    private Long releaseId;
    /**
     * 来源业务标识
     */
    private String businessType;
    /**
     * 名称
     */
    private String name;
    /**
     * 业务组织标识，方案为空时适用于全部组织
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long orgId;
    /**
     * 组织名称
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String orgName;
    /**
     * 流程名称
     */
    private String definitionName;
    /**
     * 发布版本号，零表示尚未发布
     */
    private Integer publishedVersion;
    /**
     * 是否包含下级组织
     */
    private Boolean includeChildren;
    /**
     * 匹配优先级，数值越大优先级越高
     */
    private Integer priority;
    /**
     * 启动条件树 JSON，空表示不限制
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String condition;
    /**
     * 是否启用
     */
    private Boolean enabled;
    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
