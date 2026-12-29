package sm.domain.sys.development.appsolution.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/**
 * 应用方案的可编辑成员清单，发布不更换其跨环境身份
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_app_solution")
public class AppSolutionEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 不可变方案编码
     */
    private String number;
    /**
     * 首次保存生成的跨环境唯一标识
     */
    private String lineage;
    /**
     * 方案名称
     */
    private String name;
    /**
     * 领域与应用编码，以点分隔
     */
    private String application;
    /**
     * 成员稳定键清单
     */
    private String members;
    /**
     * 最新发布版本号，未发布时为空
     */
    private String latest;
    /**
     * 草稿并发版本
     */
    @Version
    private Integer version;
}
