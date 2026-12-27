package sm.domain.demo.office.common.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "办公首页当前可见申请数量")
public record OfficeApplicationSummaryVO(
        @Schema(description = "暂存申请数量（张）") long saved,
        @Schema(description = "已提交申请数量（张）") long submitted) {
}
