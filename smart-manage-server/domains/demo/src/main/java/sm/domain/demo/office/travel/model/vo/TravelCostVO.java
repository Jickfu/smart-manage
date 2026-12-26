package sm.domain.demo.office.travel.model.vo;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "差旅费用明细详情")
public class TravelCostVO {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "费用日期")
    private LocalDate costDate;
    @Schema(description = "费用项目")
    private String item;
    @Schema(description = "金额，单位元，最多两位小数，以十进制字符串传输")
    private String amount;

}
