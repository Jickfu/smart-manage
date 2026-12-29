package sm.domain.sys.development.billconversion.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/**
 * 单据转换规则的可修改草稿，发布时产生独立的不可变快照。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_bill_conversion")
public class BillConversionEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 规则编码
     */
    private String number;
    /**
     * 规则名称
     */
    private String name;
    /**
     * 源对象业务键
     */
    private String sourceKey;
    /**
     * 目标对象业务键
     */
    private String targetKey;
    /**
     * 源对象定义版本
     */
    private Integer sourceVersion;
    /**
     * 目标对象定义版本
     */
    private Integer targetVersion;
    /**
     * 草稿及所绑定的对象结构
     */
    private String draft;
    /**
     * 最新发布版本，零为未发布
     */
    private Integer publishedVersion;
    /**
     * 是否有未发布的修改
     */
    private Boolean changed;

    /**
     * 草稿并发版本
     */
    @Version
    private Integer version;
}
