package sm.domain.sys.development.report.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** 设计选择只公开同应用单头可统计字段。 */
@Schema(description = "报表数据源和首页卡片目录")
public record ReportCatalogVO(
        @Schema(description = "可用源单据") List<Source> sources,
        @Schema(description = "已发布的报表") List<Report> reports) {
    @Schema(description = "可用源单据")
    public record Source(
            @Schema(description = "源单据对象键") String objectKey,
            @Schema(description = "显示名称") String name,
            @Schema(description = "绑定的发布版本") int version,
            @Schema(description = "是否启用审批") boolean workflow,
            @Schema(description = "可合计字段") List<Field> fields) {
    }

    @Schema(description = "可合计的单头字段")
    public record Field(
            @Schema(description = "字段稳定标识") String id,
            @Schema(description = "显示名称") String name,
            @Schema(description = "数值字段类型") String type,
            @Schema(description = "小数位数") int scale) {
    }

    @Schema(description = "首页可用报表")
    public record Report(
            @Schema(description = "报表键") String reportKey,
            @Schema(description = "显示名称") String name,
            @Schema(description = "绑定的发布版本") int version,
            @Schema(description = "是否提供合计指标") boolean hasValue) {
    }
}
