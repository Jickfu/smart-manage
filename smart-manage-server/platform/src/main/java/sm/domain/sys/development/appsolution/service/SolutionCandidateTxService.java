package sm.domain.sys.development.appsolution.service;

import java.time.LocalDateTime;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.mapper.SolutionCandidateMapper;
import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionApproveForm;
import sm.domain.sys.development.appsolution.model.form.SolutionDiscardForm;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.domain.sys.development.appsolution.service.SolutionReviewer.Evaluation;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionChecks.current;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.APPROVED;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.DISCARDED;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.DRAFT;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.require;

/** 只锁候选自身，不在人工审核期间锁定业务数据。正式切换前仍须按当时的环境复算。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class SolutionCandidateTxService {
    private final SolutionCandidateMapper mapper;
    private final SolutionReviewer reviewer;
    private final CurrentUserContext user;
    private final JsonMapper json;

    record Decision(SolutionCandidateEntity entity, Evaluation evaluation) {
    }

    /** 查看和试算也需在同一事务内复核历史行及引用。事务仅持续一次查询，不跨越人工审核。 */
    public Decision detail(SolutionCandidateEntity entity, SolutionPackage bundle) {
        return new Decision(entity, reviewer.stored(entity, bundle));
    }

    public Evaluation preview(SolutionPackage bundle, Settings settings) {
        return reviewer.evaluate(bundle, settings);
    }

    public Decision save(SolutionReviewForm request) {
        boolean create = request.id() == null;
        var entity = create ? new SolutionCandidateEntity() : locked(request.id(), request.version());
        if (create) {
            entity.setContent(reviewer.decode(request.content()));
        }
        var bundle = reviewer.unpack(entity.getContent());
        if (create) {
            var manifest = bundle.manifest();
            entity.setDigest(bundle.digest());
            entity.setNumber(manifest.number());
            entity.setName(manifest.name());
            entity.setApplication(manifest.application());
            entity.setRelease(manifest.release());
            entity.setLineage(manifest.lineage());
            entity.setCreateUser(user.getUserId());
            entity.setVersion(0);
        } else {
            check(entity.getDigest().equals(bundle.digest()), "候选制品摘要不符，请重新选择方案包");
        }
        String settings = json.writeValueAsString(request.settings());
        check(settings.length() <= 1048576, "候选设置过大，请减少样例数据");
        entity.setSettings(settings);
        var evaluation = reviewer.evaluate(bundle, request.settings());
        var previous = evaluation.review().plan().previous();
        check(previous == null || !previous.release().equals(bundle.manifest().release()), "该版本已安装，无需保存候选");
        // 缺少目标资料或组织时可以暂存。没有可供映射的工作流时不保存无法继续处理的制品。
        check(!evaluation.review().assessment().flows().isEmpty(), "没有可供映射的流程，请先核对预检问题");
        clearApproval(entity, DRAFT);
        entity.setUpdateUser(user.getUserId());
        current((create ? mapper.insert(entity) : mapper.updateById(entity)) == 1);
        return new Decision(mapper.selectById(entity.getId()), evaluation);
    }

    public Decision approve(SolutionApproveForm request) {
        var entity = locked(request.id(), request.version());
        check(DRAFT.equals(entity.getStatus()), "该候选已核准，调整后请重新保存再核准");
        var evaluation = reviewer.stored(entity);
        check(evaluation.review().plan().view().issues().isEmpty(), "存在阻止核准的问题，请刷新后重新核对");
        var directory = evaluation.review().plan().view().directory();
        check(directory == null || !directory.activate() || Boolean.TRUE.equals(request.createAndActivate()), "请确认首次创建应用并随审批切换上线");
        String confirmation = reviewer.confirmation(entity, evaluation);
        check(!confirmation.isEmpty() && confirmation.equals(request.reviewId()), "目标环境或审核设置已变化，请重新核对");
        entity.setStatus(APPROVED);
        entity.setReviewId(confirmation);
        entity.setReviewTime(LocalDateTime.now());
        entity.setReviewerId(user.getUserId());
        entity.setUpdateUser(user.getUserId());
        current(mapper.updateById(entity) == 1);
        return new Decision(mapper.selectById(entity.getId()), evaluation);
    }

    public void discard(SolutionDiscardForm request) {
        var entity = locked(request.id(), request.version());
        clearApproval(entity, DISCARDED);
        entity.setUpdateUser(user.getUserId());
        current(mapper.updateById(entity) == 1);
    }

    private static void clearApproval(SolutionCandidateEntity entity, String state) {
        entity.setStatus(state);
        entity.setReviewerId(null);
        entity.setReviewTime(null);
        entity.setReviewId(null);
    }

    private SolutionCandidateEntity locked(Long id, Integer version) {
        check(id != null && version != null, "请选择已保存的候选和版本");
        return require(mapper.lock(id), version);
    }
}
