package sm.domain.sys.development.appworkspace.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/** 每个应用最多一份编排草稿，重新创建时分配新 ID，旧窗口不能覆盖新草稿。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_workspace_navigation")
public class WorkspaceNavigationEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 应用ID
     */
    private Long appId;
    /**
     * 开始编排时的目录版本
     */
    private String baseline;
    /**
     * 菜单完整树的序列化结果
     */
    private String draft;
    /**
     * 草稿并发版本
     */
    @Version
    private Integer version;
}
