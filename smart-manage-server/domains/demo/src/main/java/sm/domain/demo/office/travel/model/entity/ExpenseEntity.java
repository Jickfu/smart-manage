package sm.domain.demo.office.travel.model.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseBillEntity;

/**
 * 差旅报销单
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_demo_expense")
public class ExpenseEntity extends BaseBillEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 编码
     */

    private String number;
    /**
     * 出差人用户 ID
     */

    private Long applicantId;
    /**
     * 出发地
     */

    private String departure;
    /**
     * 目的地
     */

    private String destination;
    /**
     * 出差开始日期
     */

    private LocalDate startDate;
    /**
     * 出差结束日期
     */

    private LocalDate endDate;
    /**
     * 出差事由
     */

    private String reason;
    /**
     * 申请预计费用合计，单位元，保留两位小数
     */

    private BigDecimal estimatedAmount;
    /**
     * 乐观锁版本，修改时必需
     */
    @Version
    private Integer version;
    /**
     * 来源出差申请 ID
     */

    private Long sourceId;
    /**
     * 来源出差申请编号
     */

    private String sourceNumber;
    /**
     * 来源出差申请的本轮审批实例 ID
     */

    private Long sourceInstanceId;
    /**
     * 触发生成的实际用户 ID，系统触发可为空
     */

    private Long triggerId;
    /**
     * 实际费用合计，单位元，草稿未补录时为零
     */

    private BigDecimal actualAmount;
}
