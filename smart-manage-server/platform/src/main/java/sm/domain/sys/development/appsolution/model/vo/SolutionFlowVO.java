package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "可供方案选择的单个流程发布版本")
public record SolutionFlowVO(
        @Schema(description = "流程编码") String key,
        @Schema(description = "发布版本名称") String name,
        @Schema(description = "流程发布版本") int version,
        @Schema(description = "所属审批单据对象键") String source,
        @Schema(description = "本版节点调用的转换规则编码") List<String> rules) {
}
