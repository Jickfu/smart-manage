package sm.domain.sys.development.billexchange.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "当前权限可用的模板列")
public record BillExchangeColumnsVO(
        @Schema(description = "按系统列、单头和各分录排序的字段") List<Column> columns,
        @Schema(description = "单次允许导入的工作表数据行数上限") int limit,
        @Schema(description = "单份模板最多可选的列数") int maxColumns) {

    @Schema(description = "交换字段")
    public record Column(
            @Schema(description = "系统列键或实体业务键与字段业务键组成的路径") String key,
            @Schema(description = "默认列标题") String title,
            @Schema(description = "模板必须保留该列") boolean required,
            @Schema(description = "填写规则或数据含义") String description) {
    }
}
