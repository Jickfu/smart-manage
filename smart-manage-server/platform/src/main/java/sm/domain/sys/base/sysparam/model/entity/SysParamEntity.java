package sm.domain.sys.base.sysparam.model.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/**
 * 系统参数实体
 *
 * @author Chekfu
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_param")
public class SysParamEntity extends BaseEntity {

    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 参数编码
     */
    private String number;

    /**
     * 参数名称
     */
    private String name;

    /**
     * 系统参数值，具体格式由所属参数定义
     */
    private String value;

    /**
     * 描述
     */
    private String description;

    /**
     * 是否系统内置
     */
    private Boolean isSystem;

    /**
     * 所属功能 ID；为空表示全局参数
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long featureId;

    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
