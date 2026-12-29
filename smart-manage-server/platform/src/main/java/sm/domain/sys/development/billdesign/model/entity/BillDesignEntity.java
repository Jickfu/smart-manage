package sm.domain.sys.development.billdesign.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseEntity;

/**
 * 单据设计草稿和当前发布版本的指针，运行时数据只取自对应的发布记录。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_sys_bill_design")
public class BillDesignEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 稳定的单据业务键
     */
    private String objectKey;
    /**
     * 草稿名称
     */
    private String name;
    /**
     * 设计草稿文本
     */
    private String draft;
    /**
     * 当前发布版本，零表示未发布
     */
    private Integer publishedVersion;
    /**
     * 发布后关联的功能标识
     */
    private Long featureId;
    /**
     * 乐观锁版本
     */
    @Version
    private Integer version;
}
