package sm.domain.workflow.process.flow.model.vo;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.system.workflow.WorkflowBusiness;

@Schema(description = "可选择的业务服务")
public record BusinessServiceVO(
        @Schema(description = "服务唯一标识，由提供方业务标识和服务编码组成") String key,
        @Schema(description = "提供方业务标识") String owner,
        @Schema(description = "提供方单据名称") String ownerName,
        @Schema(description = "服务编码") String code,
        @Schema(description = "服务名称") String name,
        @Schema(description = "发布时由服务端复核并固定的服务版本，静态服务为空") String revision,
        @Schema(description = "是否仅供提供方单据使用") boolean privateToDocument,
        @Schema(description = "是否写入业务数据") boolean writes,
        @Schema(description = "输入参数，按提供方声明顺序排列") List<WorkflowBusiness.Parameter> inputs,
        @Schema(description = "返回参数，没有返回值时为空") WorkflowBusiness.Parameter output,
        @Schema(description = "提供方所属领域ID") Long domainId,
        @Schema(description = "提供方所属领域名称") String domainName,
        @Schema(description = "领域排序号") Integer domainSeq,
        @Schema(description = "提供方所属应用ID") Long appId,
        @Schema(description = "提供方所属应用名称") String appName,
        @Schema(description = "应用排序号") Integer appSeq,
        @Schema(description = "提供方所属功能ID") Long featureId,
        @Schema(description = "提供方所属功能名称") String featureName,
        @Schema(description = "功能排序号") Integer featureSeq) {
}
