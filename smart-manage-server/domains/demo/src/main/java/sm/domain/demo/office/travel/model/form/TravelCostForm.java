package sm.domain.demo.office.travel.model.form;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "单行差旅费用")
public class TravelCostForm {
    @Schema(description = "费用日期")
    @NotNull
    private LocalDate costDate;
    @Schema(description = "费用项目")
    @NotBlank
    @Size(max = 100)
    private String item;
    @Schema(description = "金额，单位元，以正的十进制金额字符串传入，最多两位小数")
    @NotBlank
    @Pattern(regexp = "(?:0|[1-9][0-9]{0,13})(?:[.][0-9]{1,2})?")
    private String amount;
}
