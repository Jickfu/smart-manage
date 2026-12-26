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
     * 权限编码创建后固定，避免代码和授权关系指向不同的操作
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String number;
    /**
     * 定义来源，SYSTEM 由迁移交付，CUSTOM 由权限定义页面维护
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String source = "SYSTEM";
    /**
     * 仅内置管理员使用，普通角色不可新增授权
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private boolean administratorOnly;
    /**
     * 所属功能ID
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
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
