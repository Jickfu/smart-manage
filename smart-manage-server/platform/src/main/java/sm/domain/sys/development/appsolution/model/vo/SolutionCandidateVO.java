package sm.domain.sys.development.appsolution.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "目标环境候选摘要")
public record SolutionCandidateVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "候选并发版本") Integer version,
        @Schema(description = "方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "来源方案版本") String release,
        @Schema(description = "所属领域和应用编码") String application,
        @Schema(description = "来源方案跨环境身份") String lineage,
        @Schema(description = "不可变制品摘要") String digest,
        @Schema(description = "候选状态，草稿、已核准、已安装或已放弃，核准有效性以复算为准") String status,
        @Schema(description = "已安装候选对应的执行请求号") String requestId,
        @Schema(description = "核准人标识") Long reviewerId,
        @Schema(description = "核准时间") LocalDateTime reviewTime,
        @Schema(description = "最后修改时间") LocalDateTime updateTime) {
}
