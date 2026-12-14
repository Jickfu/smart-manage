package sm.domain.sys.base.permission.model.entity;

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
 * 权限持久化实体。
 *
 * @author Chekfu
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_permission")
public class PermissionEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 名称
     */
    private String name;
    /**
     * 编码
     */
    private String number;
    /**
     * 所属功能ID
     */
    private Long featureId;
    /**
     * 应用级权限的所属应用ID，转为功能级权限时在写入功能ID的同时清空此值
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long appId;

    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
