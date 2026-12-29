package sm.domain.sys.development.appsolution.model.vo;

import java.time.LocalDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.system.aop.log.BizLogOutcome;

@Schema(description = "应用方案执行记录")
public record SolutionRunVO(
        @Schema(description = "安装请求唯一标识，重试时保持不变") String requestId,
        @Schema(description = "不可变方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "领域与应用编码，以点分隔") String application,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "制品内容摘要") String digest,
        @Schema(description = "执行结果 SUCCESS 成功、FAILED 失败、UNCHANGED 无变化") String status,
        @Schema(description = "执行摘要") String message,
        @Schema(description = "创建时间") LocalDateTime createTime,
        @Schema(description = "成员变更计划") List<SolutionStepVO> items) implements BizLogOutcome {
    @Override
    public boolean logSuccessful() {
        return !"FAILED".equals(status);
    }

    @Override
    public String logReference() {
        return requestId;
    }
}
