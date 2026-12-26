package sm.domain.demo.office.travel.model.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 差旅费用明细
 */
@Data

@TableName("t_demo_travel_cost")
public class TravelCostEntity {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 所属单据 ID
     */

    private Long parentId;
    /**
     * 费用所属单据类型，TRAVEL 为预计费用，EXPENSE 为实际费用
     */

    private String billKind;
    /**
     * 单据内行序号，从一开始
     */

    private Integer sort;
    /**
     * 费用日期
     */

    private LocalDate costDate;
    /**
     * 费用项目
     */

    private String item;
    /**
     * 金额，单位元，最多两位小数
     */

    private BigDecimal amount;
}
