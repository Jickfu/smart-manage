package sm.domain.sys.scheduler.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 调度目录按领域、应用分层。执行记录目录再按任务 ID 展示当前任务。
 */
@Schema(description = "调度目录树节点输出模型")
public record SchedulerCatalogNodeVO(
        @Schema(description = "调度目录树节点键") String key,
        @Schema(description = "标题") String title,
        @Schema(description = "子节点列表") List<SchedulerCatalogNodeVO> children) {
}
