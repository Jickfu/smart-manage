package sm.domain.demo.procurement.purchaserequisition.model.form;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "采购申请明细输入表单")
@Data
public class PurchaseRequisitionEntryForm {
    @Schema(description = "ID")
    private Long id;
    @Schema(description = "物料名称")
    @NotBlank(message = "物料名称不能为空")
    @Size(max = 255, message = "物料名称不能超过255个字符")
    private String materialName;
    @Schema(description = "规格型号")
    @Size(max = 255, message = "规格型号不能超过255个字符")
    private String specification;
    @Schema(description = "单位")
    @NotBlank(message = "单位不能为空")
    @Size(max = 32, message = "单位不能超过32个字符")
    private String unit;
    @Schema(description = "数量，使用十进制字符串提交", type = "string")
    @Digits(integer = 13, fraction = 6, message = "数量整数最多13位，小数最多6位")
    @NotNull(message = "数量不能为空")
    @DecimalMin(value = "0", inclusive = false, message = "数量必须大于0")
    private BigDecimal quantity;
    @Schema(description = "需求日期")
    private LocalDate requiredDate;
    @Schema(description = "备注")
    @Size(max = 500, message = "明细备注不能超过500个字符")
    private String remark;
    @Schema(description = "明细展示排序号，写入按数组顺序重新编号")
    private Integer sort;
}
