package sm.domain.sys.development.appworkspace.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/**
 * 在线纯计算公式的一个版本，草稿可修改，发布后保留快照
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_workspace_formula")
public class WorkspaceFormulaEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 环境内唯一的函数编码
     */
    private String number;
    /**
     * 公式业务版本，从一递增
     */
    private Integer revision;
    /**
     * 参数、表达式和依赖快照
     */
    private String definition;
    /**
     * 试算参数及期望值，仅开发环境保存
     */
    private String tests;
    /**
     * 是否已发布，发布后不可更改
     */
    private Boolean released;
    /**
     * 并发版本
     */
    @Version
    private Integer version;
}
