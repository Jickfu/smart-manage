package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "目标环境应用与菜单变更")
public record SolutionDirectoryPlanVO(
        @Schema(description = "需在目标环境新建应用") boolean create,
        @Schema(description = "审批切换同时首次上线") boolean activate,
        @Schema(description = "目录确认依据") String evidence,
        @Schema(description = "变更与本地保留明细") List<Change> changes) {
    @Schema(description = "目录属性合并计划")
    public record Change(
            @Schema(description = "应用或菜单名称") String name,
            @Schema(description = "应用或菜单编码") String number,
            @Schema(description = "属性") String property,
            @Schema(description = "上次来源") String source,
            @Schema(description = "上次落地") String baseline,
            @Schema(description = "目标现状") String current,
            @Schema(description = "来源候选") String incoming,
            @Schema(description = "计划写入") String result,
            @Schema(description = "处理说明") String decision) {
    }
}
