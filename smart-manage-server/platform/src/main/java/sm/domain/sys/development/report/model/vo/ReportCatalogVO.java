package sm.domain.sys.development.report.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** 设计选择只公开同应用来源的可选列和计量关系。 */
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
            @Schema(description = "可合计字段") List<Field> fields,
            @Schema(description = "来源为代码单据") boolean code,
            @Schema(description = "单头及各级分录") List<Entry> entries,
            @Schema(description = "可按行计算进度的规则") List<Rule> rules) {
    }

    @Schema(description = "明细数据源")
    public record Entry(
            @Schema(description = "实体标识，单头为空") String id,
            @Schema(description = "名称") String name,
            @Schema(description = "父分录标识") String parentEntryId,
            @Schema(description = "父行计量字段") String parentQuantityFieldId,
            @Schema(description = "子行计量字段") String quantityFieldId,
            @Schema(description = "可选字段") List<Field> fields) {
    }

    @Schema(description = "已发布分次规则")
    public record Rule(
            @Schema(description = "规则编码") String number,
            @Schema(description = "计量实体标识") String entryId,
            @Schema(description = "计量字段标识") String fieldId) {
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
