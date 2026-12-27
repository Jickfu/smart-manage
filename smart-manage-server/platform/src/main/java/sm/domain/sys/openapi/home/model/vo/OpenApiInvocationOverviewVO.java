package sm.domain.sys.openapi.home.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放平台首页调用概况")
public record OpenApiInvocationOverviewVO(
        @Schema(description = "北京时间今日调用量") long todayTotal,
        @Schema(description = "北京时间今日调用成功量") long todaySuccess,
        @Schema(description = "近二十四小时逐小时统计，按时间升序") List<OpenApiHourlyCallsVO> hours,
        @Schema(description = "按调用量降序的前五个操作") List<OpenApiCallRankingVO> operations,
        @Schema(description = "按调用量降序的前五个第三方应用") List<OpenApiCallRankingVO> applications,
        @Schema(description = "近二十四小时最近五条失败记录") List<OpenApiRecentFailureVO> failures) {
}
