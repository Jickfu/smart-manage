package sm.domain.sys.development.appworkspace.model.entity;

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
 * 应用开发目录中的本地功能分组，与运行菜单和交付版本独立
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_workspace_group")
public class WorkspaceGroupEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 所属应用的本地标识
     */
    private Long appId;
    /**
     * 应用内唯一的分组编码
     */
    private String number;
    /**
     * 分组名称
     */
    private String name;
    /**
     * 上级分组标识，顶级分组为空，移至顶级时须写入空值
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long parentId;
    /**
     * 同级分组顺序，较小者在前
     */
    private Integer seq;
    /**
     * 分组并发版本
     */
    @Version
    private Integer version;
}
