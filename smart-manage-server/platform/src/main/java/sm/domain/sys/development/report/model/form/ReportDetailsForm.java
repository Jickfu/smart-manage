package sm.domain.sys.development.report.model.form;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import sm.system.form.PageForm;

@Getter
@Setter
@Schema(description = "查询统计分组的单头明细")
public class ReportDetailsForm extends PageForm {
    @Schema(description = "报表键")
    private String reportKey;
    @Schema(description = "报表查询返回的发布版本")
    private Integer version;
    @Schema(description = "业务日期起始日，含当日")
    private LocalDate startDate;
    @Schema(description = "业务日期截止日，含当日")
    private LocalDate endDate;
    @Schema(description = "单据状态筛选值")
    private String status;
    @Schema(description = "分组状态编码或业务月份")
    private String groupKey;
}
