package sm.domain.sys.development.report.contract;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 单头统计、分录与业务链查询的可迁移定义。字段以稳定标识和类型绑定，禁止通过报表指定表名、列名或查询表达式。 */
public record ReportDefinition(String reportKey, String name, String objectKey, int sourceVersion, String fieldId, String fieldType, Integer scale, String unit, String grouping, List<String> statuses, String period,
        @JsonInclude(JsonInclude.Include.NON_NULL) LineReport lines) {
    public ReportDefinition(String reportKey, String name, String objectKey, int sourceVersion, String fieldId, String fieldType, Integer scale, String unit, String grouping, List<String> statuses, String period) {
        this(reportKey, name, objectKey, sourceVersion, fieldId, fieldType, scale, unit, grouping, statuses, period, null);
    }
}
