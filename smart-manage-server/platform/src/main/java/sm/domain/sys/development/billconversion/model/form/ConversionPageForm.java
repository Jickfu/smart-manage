package sm.domain.sys.development.billconversion.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "转换规则分页查询")
public record ConversionPageForm(
        @Schema(description = "页码，从1开始") int pageNum,
        @Schema(description = "每页条数，最多100条") int pageSize,
        @Schema(description = "编码或名称关键字") String keyword,
        @Schema(description = "源对象业务键") String sourceKey,
        @Schema(description = "目标对象业务键") String targetKey,
        @Schema(description = "源领域编码") String domain,
        @Schema(description = "源应用编码") String app) {

}
