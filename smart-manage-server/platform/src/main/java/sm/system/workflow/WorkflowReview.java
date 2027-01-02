package sm.system.workflow;

import java.util.List;
import java.util.Map;
import java.util.Set;

import io.swagger.v3.oas.annotations.media.Schema;

/** 仅在目标端核对候选。工作流解释组织、参与人及匹配规则，应用方案负责保管制品与核准依据。 */
public interface WorkflowReview {
    @Schema(description = "指定来源流程快照")
    record Source(
            @Schema(description = "流程编码") String code,
            @Schema(description = "流程名称") String name,
            @Schema(description = "来源发布版本") int version,
            @Schema(description = "流程交付正文") String definition,
            @Schema(description = "目标已管理的流程基线") WorkflowInstallation.Baseline baseline) {
    }

    @Schema(description = "目标环境审核配置")
    record Settings(
            @Schema(description = "人员和角色映射") List<Mapping> mappings,
            @Schema(description = "拟启用的适用方案") List<Route> routes,
            @Schema(description = "试算样例") List<Sample> samples,
            @Schema(description = "明确同意自动执行的流程编码") List<String> authorizations) {
    }

    @Schema(description = "来源资料在目标端的绑定")
    record Mapping(
            @Schema(description = "资料类型，人员或角色") String kind,
            @Schema(description = "来源业务编码") String number,
            @Schema(description = "选定的目标资料标识") Long targetId) {
    }

    @Schema(description = "本地适用方案设置")
    record Route(
            @Schema(description = "流程编码") String flow,
            @Schema(description = "适用方案名称") String name,
            @Schema(description = "组织范围，指定组织或全部组织") String scope,
            @Schema(description = "指定的组织标识") Long orgId,
            @Schema(description = "是否覆盖下级组织") boolean includeChildren,
            @Schema(description = "匹配优先级") Integer priority,
            @Schema(description = "启动条件树") String condition,
            @Schema(description = "待切换的本地适用方案标识，新建时为空") Long bindingId,
            @Schema(description = "待切换的本地适用方案并发版本") Integer bindingVersion) {
    }

    @Schema(description = "审批匹配试算输入")
    record Sample(
            @Schema(description = "业务单据标识") String business,
            @Schema(description = "样例组织标识") Long orgId,
            @Schema(description = "样例字段值，明细集合使用JSON数组文本") Map<String, String> variables,
            @Schema(description = "样例申请人标识") Long applicantId) {
    }

    @Schema(description = "本地已有适用方案")
    record LocalRoute(
            @Schema(description = "当前方案设置") Route route,
            @Schema(description = "当前是否启用") boolean enabled,
            @Schema(description = "当前流程发布版本") int publishedVersion,
            @Schema(description = "业务单据标识") String business) {
    }

    @Schema(description = "单个试算样例的结果")
    record Trial(
            @Schema(description = "试算序号，从一开始") int index,
            @Schema(description = "组织、命中的适用方案或无法匹配的原因") String match,
            @Schema(description = "模拟路径与自审提示") List<String> notes) {
    }

    @Schema(description = "工作流对候选配置的核对结果")
    record Assessment(
            @Schema(description = "流程候选") List<Flow> flows,
            @Schema(description = "引用位置及映射结果") List<Reference> references,
            @Schema(description = "当前本地适用方案") List<LocalRoute> bindings,
            @Schema(description = "本地组织名称") Map<Long, String> orgNames,
            @Schema(description = "样例申请人名称") Map<Long, String> applicantNames,
            @Schema(description = "适用范围及方案变更") List<String> details,
            @Schema(description = "组织任职和参与人核对结果") List<String> seats,
            @Schema(description = "逐条试算结果") List<Trial> trials,
            @Schema(description = "核准前须处理的问题") List<String> issues,
            @Schema(description = "目标依赖核对依据，仅限服务端使用") String evidence,
            @Schema(description = "流程落地计划，仅限服务端使用") List<WorkflowInstallation.Plan> plans) {
    }

    @Schema(description = "本次拟换绑的现场流程发布版")
    record Previous(
            @Schema(description = "现场流程编码") String code,
            @Schema(description = "现场发布版本") int version,
            @Schema(description = "本次拟换绑的适用方案名称") List<String> bindings,
            @Schema(description = "去除脚本正文的原流程图") String model) {
    }

    @Schema(description = "目标流程预览")
    record Flow(
            @Schema(description = "流程编码") String code,
            @Schema(description = "业务单据标识") String business,
            @Schema(description = "是否包含需要专项授权的能力") boolean restricted,
            @Schema(description = "映射后的候选流程图") String model,
            @Schema(description = "按原发布版本归并的现场流程") List<Previous> previous,
            @Schema(description = "可用于启动条件的字段及类型") Map<String, String> fields,
            @Schema(description = "明细集合字段及类型") Map<String, Map<String, String>> collections,
            @Schema(description = "依赖和授权说明") List<String> details,
            @Schema(description = "启动条件字段名称") Map<String, String> conditionLabels,
            @Schema(description = "明细集合及字段名称") Map<String, String> detailLabels,
            @Schema(description = "候选业务单据的条件输入控件及可选值") Map<String, WorkflowBusiness.FieldHint> fieldHints) {
    }

    @Schema(description = "目标环境引用核对项")
    record Reference(
            @Schema(description = "资料类型") String kind,
            @Schema(description = "来源业务编码") String number,
            @Schema(description = "使用位置") List<String> locations,
            @Schema(description = "同编码候选标识") Long suggestedId,
            @Schema(description = "同编码候选名称") String suggestedName,
            @Schema(description = "当前选定的目标资料名称") String targetName) {
    }

    Assessment assess(List<Source> sources, Map<String, WorkflowDelivery.Candidate> candidates, Settings settings, Set<String> changedBills, Set<String> affectedRules);
}
