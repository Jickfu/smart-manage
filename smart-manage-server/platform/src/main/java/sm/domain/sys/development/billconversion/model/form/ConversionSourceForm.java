package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "选择有权读取的源单")
public record ConversionSourceForm(
        @Schema(description = "源对象业务键") String objectKey,
        @Schema(description = "源对象定义版本") int version,
        @Schema(description = "预期组织ID") long expectedOrgId,
        @Schema(description = "页码，从1开始") int pageNum,
        @Schema(description = "每页条数") int pageSize,
        @Schema(description = "完整单号") String number) {

}
