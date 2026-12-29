package sm.domain.sys.development.billconversion.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "按目标字段选择资料常量")
public record ConversionConstantForm(
        @Schema(description = "目标对象业务键") String objectKey,
        @Schema(description = "目标定义版本") int version,
        @Schema(description = "预期组织ID") long expectedOrgId,
        @Schema(description = "目标实体作用域") String scope,
        @Schema(description = "目标字段标识") String fieldId,
        @Schema(description = "页码，从1开始") int pageNum,
        @Schema(description = "每页条数") int pageSize,
        @Schema(description = "编码或名称关键字") String keyword,
        @Schema(description = "指定回显的资料标识") List<Long> ids) {

}
