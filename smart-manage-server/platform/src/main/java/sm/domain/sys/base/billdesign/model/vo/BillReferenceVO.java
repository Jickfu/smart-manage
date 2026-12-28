package sm.domain.sys.base.billdesign.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "引用提供方公开的候选投影")
public record BillReferenceVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "编码") String number,
        @Schema(description = "名称") String name) {
}
