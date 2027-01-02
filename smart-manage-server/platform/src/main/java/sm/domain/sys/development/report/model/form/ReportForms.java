package sm.domain.sys.development.report.model.form;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;

@Schema(description = "应用报表和首页请求")
public final class ReportForms {
    private ReportForms() {
    }
    @Schema(description = "按应用查询")
    public record Application(
            @Schema(description = "领域与应用编码") String application) {
    }

    @Schema(description = "读取报表设计")
    public record Open(
            @Schema(description = "领域与应用编码") String application,
            @Schema(description = "ID") Long id) {
    }

    @Schema(description = "保存统计报表")
    public record Save(
            @Schema(description = "ID") Long id,
            @Schema(description = "当前并发版本") Integer version,
            @Schema(description = "设计内容") ReportDefinition definition,
            @Schema(description = "新建时的开发分组标识") Long workspaceGroupId) {
    }

    @Schema(description = "发布统计报表")
    public record Publish(
            @Schema(description = "领域与应用编码") String application,
            @Schema(description = "ID") Long id,
            @Schema(description = "当前并发版本") Integer version) {
    }

    @Schema(description = "保存首页编排")
    public record SaveHome(
            @Schema(description = "领域与应用编码") String application,
            @Schema(description = "当前并发版本") Integer version,
            @Schema(description = "设计内容") HomeLayout definition) {
    }

    @Schema(description = "发布首页编排")
    public record PublishHome(
            @Schema(description = "领域与应用编码") String application,
            @Schema(description = "当前并发版本") Integer version) {
    }

    @Schema(description = "以查询范围输出已发布报表")
    public record Output(
            @Schema(description = "已执行的查询条件") Query query,
            @Schema(description = "报表发布版本") int version) {
    }

    @Schema(description = "查询报表汇总与分组")
    public record Query(
            @Schema(description = "报表键") String reportKey,
            @Schema(description = "业务日期起始日，含当日") LocalDate startDate,
            @Schema(description = "业务日期截止日，含当日") LocalDate endDate,
            @Schema(description = "单据状态筛选值") String status,
            @Schema(description = "按单号与授权输出列过滤") String keyword,
            @Schema(description = "行进度，OPEN 或 DONE") String progress,
            @Schema(description = "按已选字段标识分别匹配显示文本") java.util.Map<String, String> terms) {
        public Query(String reportKey, LocalDate startDate, LocalDate endDate, String status, String keyword, String progress) {
            this(reportKey, startDate, endDate, status, keyword, progress, null);
        }

        public Query(String reportKey, LocalDate startDate, LocalDate endDate, String status) {
            this(reportKey, startDate, endDate, status, null, null);
        }
    }
}
