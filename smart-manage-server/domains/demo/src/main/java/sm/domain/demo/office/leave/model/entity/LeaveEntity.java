package sm.domain.demo.office.leave.model.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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
import sm.domain.sys.development.billdesign.contract.BillReference;
import sm.system.entity.BaseBillEntity;

/**
 * 请假样板单据
 */
@Data
@EqualsAndHashCode(callSuper = true)
@BillDefinition(objectKey = "demo.office.leave", name = "请假申请", version = 2)
@TableName("t_demo_leave")
public class LeaveEntity extends BaseBillEntity {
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
     * 客户端生成的请假草稿 UUID
     */
    private String clientKey;
    /**
     * 申请人用户 ID
     */
    @BillField(id = "applicantId", name = "申请人")
    @BillReference(type = BillReference.Kind.USER)
    private Long applicantId;
    /**
     * 请假类型，取值 ANNUAL、SICK、PERSONAL 或 OTHER
     */
    @BillField(id = "leaveType", name = "请假类型", writable = true, required = true, options = {"ANNUAL", "SICK", "PERSONAL", "OTHER"}, optionLabels = {"年假", "病假", "事假", "其他"})
    private String leaveType;
    /**
     * 请假开始时间
     */
    @BillField(id = "startTime", name = "请假开始时间", writable = true, required = true)
    private LocalDateTime startTime;
    /**
     * 请假结束时间
     */
    @BillField(id = "endTime", name = "请假结束时间", writable = true, required = true)
    private LocalDateTime endTime;
    /**
     * 请假天数，单位为天，最多两位小数
     */
    @BillField(id = "days", name = "请假天数", writable = true, required = true, precision = 6, scale = 2)
    private BigDecimal days;
    /**
     * 请假事由
     */
    @BillField(id = "reason", name = "请假事由", writable = true, required = true, maxLength = 2000)
    private String reason;
    /**
     * 最近一轮审批的工作流实例 ID，未发起时为空
     */
    private Long currentInstanceId;
    /**
     * 最近一轮审批的结果，未结束时可为空
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String lastOutcome;
    /**
     * 乐观锁版本，修改已有记录时使用
     */
    @Version
    private Integer version;
}
