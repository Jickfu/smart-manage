package sm.domain.sys.message.home.model.vo;

import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "邮件投递概况")
public record EmailSummaryVO(
        @Schema(description = "北京时间统计日期") LocalDate today,
        @Schema(description = "当前等待发送的任务数") long pending,
        @Schema(description = "当前等待重试的任务数，含尚未到期的重试") long retryWait,
        @Schema(description = "已到可发时间的任务最长等待秒数，无就绪任务时为零") long oldestWaitSeconds,
        @Schema(description = "含今日的连续七天任务结果") List<EmailDayVO> trends) {
}
