package sm.domain.sys.message.home.model.vo;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "单日邮件任务结果")
public record EmailDayVO(
        @Schema(description = "北京时间完成日期") LocalDate date,
        @Schema(description = "SMTP 已接受任务数") long accepted,
        @Schema(description = "最终失败任务数") long failed,
        @Schema(description = "结果未知任务数") long unknown) {
}
