package sm.domain.sys.development.billdesign.model.vo;

import java.time.LocalDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "单据操作的脱敏执行诊断")
public record BillExecutionVO(
        @Schema(description = "执行标识") String executionId,
        @Schema(description = "业务对象键") String objectKey,
        @Schema(description = "发布版本") int publishedVersion,
        @Schema(description = "操作编码") String commandKey,
        @Schema(description = "处理器版本键") String handlerKey,
        @Schema(description = "耗时微秒") long elapsedMicros,
        @Schema(description = "服务和插件阶段") List<Phase> phases,
        @Schema(description = "业务事务结果") String outcome,
        @Schema(description = "脱敏原因") String reason,
        @Schema(description = "执行时间") LocalDateTime createTime,
        @Schema(description = "本人站内通知状态") String delivery,
        @Schema(description = "通知领取次数") int attempts,
        @Schema(description = "脱敏投递原因") String deliveryReason) {
    @Schema(description = "同一绑定的回调汇总")
    public record Phase(
            @Schema(description = "阶段") String event,
            @Schema(description = "版本键") String handler,
            @Schema(description = "绑定标识") String binding,
            @Schema(description = "调用次数") int calls,
            @Schema(description = "耗时微秒") long micros,
            @Schema(description = "是否全部正常返回") boolean success) {
    }
}
