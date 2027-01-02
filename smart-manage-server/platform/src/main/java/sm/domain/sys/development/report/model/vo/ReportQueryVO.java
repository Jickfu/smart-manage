package sm.domain.sys.development.report.model.vo;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportTable;

@Schema(description = "报表查询结果")
public record ReportQueryVO(
        @Schema(description = "设计内容") ReportDefinition definition,
        @Schema(description = "绑定的发布版本") int version,
        @Schema(description = "业务日期起始日，含当日") LocalDate startDate,
        @Schema(description = "业务日期截止日，含当日") LocalDate endDate,
        @Schema(description = "总计及分组结果") BillStatistics.Summary summary,
        @Schema(description = "按行查询的授权列及完整结果") ReportTable table,
        @Schema(description = "本次取数时间") java.time.LocalDateTime queriedAt) {
    public ReportQueryVO(ReportDefinition definition, int version, LocalDate startDate, LocalDate endDate, BillStatistics.Summary summary) {
        this(definition, version, startDate, endDate, summary, null, java.time.LocalDateTime.now());
    }
}
