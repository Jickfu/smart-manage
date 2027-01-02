package sm.domain.sys.development.appsolution.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appsolution.converter.SolutionCandidateConverter;
import sm.domain.sys.development.appsolution.mapper.SolutionCandidateMapper;
import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionApproveForm;
import sm.domain.sys.development.appsolution.model.form.SolutionDiscardForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionCandidateVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionReviewVO;
import sm.domain.sys.development.appsolution.service.SolutionCandidateTxService.Decision;
import sm.system.aop.log.BizLog;
import sm.system.response.PageData;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.APPROVED;
import static sm.domain.sys.development.appsolution.service.SolutionReviewChecks.require;

/** 目标端候选仅供内置管理员处理。审核不写正式资源，安装时重新核验核准依据。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class SolutionCandidateService {
    private final SolutionCandidateMapper mapper;
    private final SolutionCandidateConverter converter;
    private final SolutionCandidateTxService tx;
    private final SolutionReviewer reviewer;

    public PageData<SolutionCandidateVO> candidatePage(SolutionPageForm request) {
        String keyword = request.getKeyword() == null ? "" : request.getKeyword().strip();
        var page = mapper.summaries(new Page<>(request.getPageNum(), request.getPageSize()), keyword, request.getApplication());
        return PageData.of(page.getTotal(), request.getPageNum(), request.getPageSize(), page.getRecords().stream().map(converter::toVO).toList());
    }

    public SolutionReviewVO candidateDetail(SolutionIdForm request) {
        check(request.id() != null, "请选择待审核候选");
        var entity = require(mapper.selectById(request.id()), null);
        return result(tx.detail(entity, reviewer.unpack(entity.getContent())));
    }

    public SolutionReviewVO previewCandidate(SolutionReviewForm request) {
        SolutionReviewChecks.request(request);
        SolutionCandidateEntity current = request.id() == null ? null : require(mapper.selectById(request.id()), request.version());
        var bundle = reviewer.unpack(current == null ? reviewer.decode(request.content()) : current.getContent());
        check(current == null || bundle.digest().equals(current.getDigest()), "候选制品摘要不符，请重新选择方案包");
        // 试算含尚未保存的本地设置，不能拿试算结果核准另一份已保存草稿。
        return tx.preview(bundle, request.settings()).view(converter.toVO(current), "", false);
    }

    @BizLog(value = "保存应用方案候选", recordRequest = false, recordResponse = false)
    public SolutionReviewVO saveCandidate(SolutionReviewForm request) {
        SolutionReviewChecks.request(request);
        return result(tx.save(request));
    }

    @BizLog(value = "核准应用方案候选", recordRequest = false, recordResponse = false)
    public SolutionReviewVO approveCandidate(SolutionApproveForm request) {
        check(request.reviewId() != null && request.reviewId().matches("[a-f0-9]{64}"), "请先保存并核对候选");
        return result(tx.approve(request));
    }

    @BizLog(value = "放弃应用方案候选", recordRequest = false, recordResponse = false)
    public boolean discardCandidate(SolutionDiscardForm request) {
        tx.discard(request);
        return true;
    }

    private SolutionReviewVO result(Decision decision) {
        var entity = decision.entity();
        String reviewId = reviewer.confirmation(entity, decision.evaluation());
        boolean approved = APPROVED.equals(entity.getStatus()) && !reviewId.isEmpty() && reviewId.equals(entity.getReviewId());
        return decision.evaluation().view(converter.toVO(entity), reviewId, approved);
    }
}
