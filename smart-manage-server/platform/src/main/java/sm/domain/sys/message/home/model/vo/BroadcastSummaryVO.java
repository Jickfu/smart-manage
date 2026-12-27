package sm.domain.sys.message.home.model.vo;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "全站公告发布概况")
public record BroadcastSummaryVO(
        @Schema(description = "北京时间统计日期") LocalDate today,
        @Schema(description = "待发布或发布中的公告数") long pending,
        @Schema(description = "当前发布失败的公告数") long failed,
        @Schema(description = "今日已发布的公告数") long published) {
}
