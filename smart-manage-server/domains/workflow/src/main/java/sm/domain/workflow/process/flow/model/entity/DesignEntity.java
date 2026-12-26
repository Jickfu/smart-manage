package sm.domain.workflow.process.flow.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/** 流程定义草稿。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_workflow_design")
public class DesignEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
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
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
