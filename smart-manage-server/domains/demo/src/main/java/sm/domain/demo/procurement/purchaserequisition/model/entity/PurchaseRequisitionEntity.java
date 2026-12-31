package sm.domain.demo.procurement.purchaserequisition.model.entity;

import java.time.LocalDate;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.domain.sys.development.billdesign.contract.BillDefinition;
import sm.domain.sys.development.billdesign.contract.BillField;
import sm.system.entity.BaseBillEntity;

/**
 * 采购申请聚合根。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@BillDefinition(objectKey = "demo.procurement.purchase-requisition", name = "采购申请", entries = {
        @BillDefinition.Entry(id = "purchaseItems", key = "items", name = "采购明细", type = PurchaseRequisitionEntryEntity.class)
})
@TableName("t_demo_purchase_requisition")
public class PurchaseRequisitionEntity extends BaseBillEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 业务编码
     */
    private String number;
    /**
     * 主题
     */
    @BillField(id = "head_subject", name = "主题", writable = true, required = true, maxLength = 255)
    private String subject;
    /**
     * 申请人ID
     */
    private Long applicantId;
    /**
     * 需求日期
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @BillField(id = "head_requiredDate", name = "需求日期", writable = true)
    private LocalDate requiredDate;
    /**
     * 申请原因
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @BillField(id = "head_reason", name = "申请原因", writable = true, maxLength = 1000)
    private String reason;
    /**
     * 乐观锁版本号
     */
    @Version
    private Integer version;
}
