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
        @Schema(description = "应用目录变更计划") SolutionDirectoryPlanVO directory,
        @Schema(description = "可定位的升级冲突。无权限查看的资源正文不随诊断返回") List<Conflict> conflicts) {
    @Schema(description = "资源升级冲突，键和版本来自检查现场，不从错误文字反推")
    public record Conflict(@Schema(description = "冲突类型") String code,
            @Schema(description = "资源类型") String kind,
            @Schema(description = "资源稳定键") String key,
            @Schema(description = "本次来源版本，无对应成员时为空") Integer sourceVersion,
            @Schema(description = "目标本地发布版本，无法确认时为空") Integer localVersion,
            @Schema(description = "可展示的具体阻断原因") String reason) {
    }
}
