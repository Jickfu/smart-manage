package sm.domain.demo.office.travel.model.form;

import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "按来源出差单号查询差旅报销单草稿")
public class ExpenseListForm extends sm.system.form.PageForm {
    @Schema(description = "来源出差申请编号，精确匹配")
    @Size(max = 100)
    private String sourceNumber;
    @Schema(description = "来源出差申请 ID，原单跳转时按实际来源匹配")
    private Long sourceId;
    @Schema(description = "来源审批轮次 ID，原单跳转时限定为当前轮次")
    private Long sourceInstanceId;
}
