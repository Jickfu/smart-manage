package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "替换已发布对象的本地字段权限")
public record BillFieldAccessForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "当前发布版本") Integer publishedVersion,
        @Schema(description = "字段授权版本") Integer version,
        @Schema(description = "纳入管控的全部字段，空集合解除管控") List<Grant> fields) {
    @Schema(description = "单个受管字段授权")
    public record Grant(
            @Schema(description = "字段稳定标识") String fieldId,
            @Schema(description = "只读角色ID") List<Long> readers,
            @Schema(description = "允许写入的角色ID，自动包含读取") List<Long> writers) {
    }
}
