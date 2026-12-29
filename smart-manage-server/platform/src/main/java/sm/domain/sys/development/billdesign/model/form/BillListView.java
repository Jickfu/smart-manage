package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "列表视图，字段路径只允许稳定字段标识、公开引用属性和系统字段")
public record BillListView(
        @Schema(description = "显示列和默认布局") List<Column> columns,
        @Schema(description = "快捷搜索字段") List<String> quick,
        @Schema(description = "快捷匹配方式") String match,
        @Schema(description = "常用条件字段") List<String> common,
        @Schema(description = "方案查询字段") List<String> advanced,
        @Schema(description = "强制生效的固定条件") List<Filter> fixedFilters,
        @Schema(description = "初次打开的可清空条件") List<Filter> defaultFilters,
        @Schema(description = "展开明细的实体标识，空为单头分页") String detailId,
        @Schema(description = "默认排序列标识") String sortId,
        @Schema(description = "排序方向") String sortOrder,
        @Schema(description = "允许一个分录中不同的行分别满足多个条件") Boolean separateRows) {

    @Schema(description = "列表列定义")
    public record Column(
            @Schema(description = "列标识") String id,
            @Schema(description = "字段路径") String path,
            @Schema(description = "列标题") String title,
            @Schema(description = "列宽") Integer width,
            @Schema(description = "固定位置") String fixed,
            @Schema(description = "对齐方式") String align,
            @Schema(description = "显示格式") String format,
            @Schema(description = "分录汇总方式") String aggregate,
            @Schema(description = "打开单据详情") Boolean link,
            @Schema(description = "允许排序") Boolean sortable,
            @Schema(description = "允许表头筛选") Boolean filterable,
            @Schema(description = "默认隐藏") Boolean hidden) {
    }

    @Schema(description = "设计时的固定或默认条件")
    public record Filter(
            @Schema(description = "字段路径") String path,
            @Schema(description = "筛选运算符") String operator,
            @Schema(description = "筛选参数，按所选字段类型解析") List<String> values) {
    }
}
