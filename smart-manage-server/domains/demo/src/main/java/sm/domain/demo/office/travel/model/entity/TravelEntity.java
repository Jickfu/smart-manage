package sm.domain.demo.office.travel.model.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.entity.BaseBillEntity;

/**
 * 出差申请
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_demo_travel")
public class TravelEntity extends BaseBillEntity {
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
     * 客户端生成的出差草稿 UUID
     */

    private String clientKey;
    /**
     * 最近一轮的流程实例 ID，未发起为空
     */

    private Long currentInstanceId;
    /**
     * 最近一轮审批结果，未结束为空
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String lastOutcome;
}
