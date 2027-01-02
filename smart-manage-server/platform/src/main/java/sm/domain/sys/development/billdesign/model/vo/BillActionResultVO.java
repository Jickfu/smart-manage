package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "自定义操作的逐单结果")
public record BillActionResultVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "执行标识，预览为空") String executionId,
        @Schema(description = "是否成功") boolean success,
        @Schema(description = "处理说明或业务错误") String message,
        @Schema(description = "本次服务返回的变更") List<Change> changes) {

    @Schema(description = "操作将回填的授权字段")
    public record Change(
            @Schema(description = "实体名称") String entity,
            @Schema(description = "父行序号") Integer parentPosition,
            @Schema(description = "行序号，单头为空") Integer position,
            @Schema(description = "字段名称") String field,
            @Schema(description = "回填后的值") Object value,
            @Schema(description = "是否新增行") boolean inserted) {
    }
}
