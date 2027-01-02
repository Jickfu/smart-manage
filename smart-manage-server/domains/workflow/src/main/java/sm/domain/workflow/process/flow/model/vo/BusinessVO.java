package sm.domain.workflow.process.flow.model.vo;

import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.system.workflow.WorkflowBusiness;

@Data

@Schema(description = "可接入的业务单据")
public class BusinessVO {
    @Schema(description = "功能已从新建候选目录中隐藏")
    private boolean directoryHidden;
    @Schema(description = "业务标识")
    private String key;
    @Schema(description = "当前已发布的单据版本，固定提供方为空")
    private String revision;
    @Schema(description = "名称")
    private String name;
    @Schema(description = "所属领域ID")
    private Long domainId;
    @Schema(description = "所属领域名称")
    private String domainName;
    @Schema(description = "领域排序号")
    private Integer domainSeq;
    @Schema(description = "所属应用ID")
    private Long appId;
    @Schema(description = "所属应用名称")
    private String appName;
    @Schema(description = "应用排序号")
    private Integer appSeq;
    @Schema(description = "所属功能ID")
    private Long featureId;
    @Schema(description = "所属功能名称")
    private String featureName;
    @Schema(description = "功能排序号")
    private Integer featureSeq;
    @Schema(description = "功能标识")
    private String featureKey;
    @Schema(description = "供条件判断的业务字段和类型")
    private Map<String, WorkflowBusiness.FieldType> conditionFields;
    @Schema(description = "字段标识与显示名")
    private Map<String, String> conditionLabels;
    @Schema(description = "允许按同行条件匹配的明细集合及其列")
    private Map<String, Map<String, WorkflowBusiness.FieldType>> detailFields;
    @Schema(description = "明细集合和列的显示名")
    private Map<String, String> detailLabels;
    @Schema(description = "单头和明细条件的输入控件及可选值")
    private Map<String, WorkflowBusiness.FieldHint> fieldHints;
    @Schema(description = "当前单据可选的公开服务和本单据私有服务")
    private List<BusinessServiceVO> services;
}
