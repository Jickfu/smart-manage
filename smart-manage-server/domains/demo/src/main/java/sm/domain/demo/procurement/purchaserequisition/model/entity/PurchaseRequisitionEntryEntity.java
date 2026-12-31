package sm.domain.demo.procurement.purchaserequisition.model.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.domain.sys.development.billdesign.contract.BillField;
import sm.system.entity.BaseEntity;

/**
 * 采购申请明细，生命周期完全从属于采购申请。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_demo_purchase_requisition_entry")
public class PurchaseRequisitionEntryEntity extends BaseEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 父ID
     */
    private Long parentId;
    /**
     * 物料名称
     */
    @BillField(id = "item_materialName", name = "物料名称", writable = true, required = true, maxLength = 255)
    private String materialName;
    /**
     * 规格型号
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @BillField(id = "item_specification", name = "规格型号", writable = true, maxLength = 255)
    private String specification;
    /**
     * 单位
     */
    @BillField(id = "item_unit", name = "单位", writable = true, required = true, maxLength = 32)
    private String unit;
    /**
     * 数量
     */
    @BillField(id = "item_quantity", name = "数量", writable = true, required = true, precision = 19, scale = 6)
    private BigDecimal quantity;
    /**
     * 需求日期
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @BillField(id = "item_requiredDate", name = "需求日期", writable = true)
    private LocalDate requiredDate;
    /**
     * 备注
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @BillField(id = "item_remark", name = "备注", writable = true, maxLength = 500)
    private String remark;
    /**
     * 排序号
     */
    private Integer sort;
}
