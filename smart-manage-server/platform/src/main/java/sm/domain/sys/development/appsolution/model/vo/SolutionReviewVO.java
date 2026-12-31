package sm.domain.sys.development.appsolution.model.vo;

import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.system.workflow.WorkflowReview.Flow;
import sm.system.workflow.WorkflowReview.LocalRoute;
import sm.system.workflow.WorkflowReview.Reference;
import sm.system.workflow.WorkflowReview.Settings;
import sm.system.workflow.WorkflowReview.Trial;

@Schema(description = "目标环境核对和试算结果")
public record SolutionReviewVO(
        @Schema(description = "已保存的候选摘要") SolutionCandidateVO candidate,
        @Schema(description = "设计对象与规则变更计划") SolutionPlanVO plan,
        @Schema(description = "待审核设置") Settings settings,
        @Schema(description = "候选流程及业务字段") List<Flow> flows,
        @Schema(description = "环境映射与引用位置") List<Reference> references,
        @Schema(description = "当前本地适用方案") List<LocalRoute> bindings,
        @Schema(description = "组织名称") Map<Long, String> orgNames,
        @Schema(description = "样例申请人名称") Map<Long, String> applicantNames,
        @Schema(description = "适用范围及方案变更") List<String> details,
        @Schema(description = "组织任职和参与人核对结果") List<String> seats,
        @Schema(description = "逐条试算结果") List<Trial> trials,
        @Schema(description = "所有阻止核准的问题") List<String> issues,
        @Schema(description = "待核对的摘要，存在问题时为空") String reviewId,
        @Schema(description = "本次复算是否仍与已核准的内容和环境一致") boolean approved) {
}
