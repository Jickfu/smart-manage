package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;
import sm.domain.sys.development.appsolution.model.vo.SolutionCandidateVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionReviewVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Installed;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;
import sm.system.workflow.WorkflowReview.Assessment;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.APPROVED;

/** 使用与普通方案预检相同的目标计划。只读预览、重新打开和最终核准都必须重建候选目录。 */
@Component
@RequiredArgsConstructor
class SolutionReviewer {
    private final SolutionArchive archive;
    private final SolutionPlanner planner;
    private final JsonMapper json;

    /** 不能只确认 ZIP。目标安装基线、候选落地版本、作用范围和受限能力的变化都需要再次核对。 */
    private record Confirmation(Long candidateId, int version, String digest, String settings, Installed installed, List<Baseline> baseline,
            List<SolutionStepVO> items, List<String> impacts, String evidence, String publications,
            @JsonInclude(JsonInclude.Include.NON_NULL) SolutionDirectoryPlanVO directory) {
    }

    record Evaluation(Settings settings, SolutionPlanner.Review review) {
        SolutionReviewVO view(SolutionCandidateVO candidate, String reviewId, boolean approved) {
            var plan = review.plan().view();
            var result = review.assessment();
            return new SolutionReviewVO(candidate, plan, settings, result.flows(), result.references(), result.bindings(), result.orgNames(),
                    result.applicantNames(), result.details(), result.seats(), result.trials(), plan.issues(), reviewId, approved);
        }
    }

    byte[] decode(String content) {
        return archive.decode(content);
    }

    SolutionPackage unpack(byte[] content) {
        var bundle = archive.parse(content);
        check(bundle.manifest().hasFlows(), "普通方案包请使用安装预检，无需保存流程候选");
        return bundle;
    }

    Evaluation stored(SolutionCandidateEntity entity) {
        return stored(entity, unpack(entity.getContent()));
    }

    Evaluation stored(SolutionCandidateEntity entity, SolutionPackage bundle) {
        check(bundle.digest().equals(entity.getDigest()), "候选制品摘要不符，请重新选择方案包");
        return evaluate(bundle, json.readValue(entity.getSettings(), Settings.class));
    }

    Evaluation evaluate(SolutionPackage bundle, Settings settings) {
        verifySelection(bundle.manifest(), settings);
        var review = planner.review(bundle, settings);
        // 所有权冲突、可选领域缺失等可能在构造目录前阻止审核。仍需让已保存候选可查看、可放弃。
        if (review.assessment() == null) {
            check(!review.plan().view().issues().isEmpty(), "未能完成流程依赖核对");
            review = new SolutionPlanner.Review(review.plan(), new Assessment(List.of(), List.of(), List.of(), Map.of(), Map.of(), List.of(), List.of(), List.of(), List.of(), "", List.of()));
        }
        return new Evaluation(settings, review);
    }

    private static void verifySelection(Manifest manifest, Settings settings) {
        var codes = manifest.ofKind(SolutionPackage.FLOW).stream().map(SolutionPackage.Member::key).collect(Collectors.toSet());
        check(codes.containsAll(settings.authorizations()) && settings.routes().stream().allMatch(route -> codes.contains(route.flow())),
                "只能为本包选定的流程设置适用范围和自动执行授权");
        var businesses = Set.copyOf(manifest.selection().bills());
        check(settings.samples().stream().allMatch(sample -> businesses.contains(sample.business())), "试算单据不属于本方案");
    }

    String confirmation(SolutionCandidateEntity entity, Evaluation evaluation) {
        var plan = evaluation.review().plan();
        if (!plan.view().issues().isEmpty()) {
            return "";
        }
        var assessment = evaluation.review().assessment();
        check(!assessment.flows().isEmpty() && assessment.evidence() != null && !assessment.evidence().isBlank(), "流程核对依据不完整");
        // 核准只改变状态并推进一次乐观锁，复核时还原当时确认的草稿修订。重新保存即使数据相同也必须重新核准。
        int revision = APPROVED.equals(entity.getStatus()) ? entity.getVersion() - 1 : entity.getVersion();
        var confirmation = new Confirmation(entity.getId(), revision, entity.getDigest(), entity.getSettings(), plan.previous(), plan.baseline(),
                plan.view().items(), plan.view().impacts(), assessment.evidence(), SolutionArchive.hash(json.writeValueAsBytes(assessment.plans())), plan.view().directory());
        return SolutionArchive.hash(json.writeValueAsBytes(confirmation));
    }
}
