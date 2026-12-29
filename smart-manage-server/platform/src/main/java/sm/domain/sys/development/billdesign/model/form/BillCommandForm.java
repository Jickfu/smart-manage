package sm.domain.sys.development.billdesign.model.form;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "已发布单据请求")
public record BillCommandForm(
        @Schema(description = "对象业务键") String objectKey,
        @Schema(description = "详情或删除要求匹配的定义版本") Integer publishedVersion,
        @Schema(description = "ID") Long id,
        @Schema(description = "单据版本，修改时必传") Integer version) {

}
