package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

@Schema(description = "整包安装预检结果")
public record SolutionPlanVO(
        @Schema(description = "不可变方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "来源方案跨环境身份") String lineage,
        @Schema(description = "发布说明") String description,
        @Schema(description = "领域与应用编码，以点分隔") String application,
        @Schema(description = "方案版本号，格式为主版本.次版本.修订号") String release,
        @Schema(description = "制品内容摘要") String digest,
        @Schema(description = "目标环境的预检计划摘要，只读或存在冲突时为空") String planId,
        @Schema(description = "目标已装版本号，首次安装为空") String previous,
        @Schema(description = "成员变更计划") List<SolutionStepVO> items,
        @Schema(description = "阻止执行的冲突原因") List<String> issues,
        @Schema(description = "设计对象定义正文，供当前前端校验插件处理器") List<JsonNode> definitions,
        @Schema(description = "不能直接安装，含流程时须另行核准候选") boolean readOnly,
        @Schema(description = "受候选单据和转换变动影响的目标环境启用方案") List<String> impacts,
        @Schema(description = "应用目录变更计划") SolutionDirectoryPlanVO directory) {
}
