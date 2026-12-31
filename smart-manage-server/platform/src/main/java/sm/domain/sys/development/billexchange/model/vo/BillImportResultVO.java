package sm.domain.sys.development.billexchange.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "整批校验或导入结果，预检不写入，正式导入全成全败")
public record BillImportResultVO(
        @Schema(description = "尚无已提交回执，可以原请求标识重试") boolean pending,
        @Schema(description = "已提交的业务记录序号范围，预检为空") List<String> committedRows,
        @Schema(description = "单据或资料总数，分录不重复计数") int total,
        @Schema(description = "已校验通过或已处理的记录数，含初始化时内容相同的记录") int success,
        @Schema(description = "校验未通过的记录数") int failed,
        @Schema(description = "以原始数据行定位的问题") List<String> errors,
        @Schema(description = "未参与预检的步骤和初始化复用提示") List<String> warnings) {
}
