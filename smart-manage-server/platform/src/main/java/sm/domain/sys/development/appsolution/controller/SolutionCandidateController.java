package sm.domain.sys.development.appsolution.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appsolution.constant.AppSolutionPermission;
import sm.domain.sys.development.appsolution.model.form.SolutionApproveForm;
import sm.domain.sys.development.appsolution.model.form.SolutionCandidateInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionDiscardForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionCandidateVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionReviewVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.service.SolutionCandidateService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class SolutionCandidateController {
    private final SolutionCandidateService service;
    private final SolutionInstallService installer;

    @PostMapping("/sys/development/app-solution/candidatePage")
    @SaCheckPermission(AppSolutionPermission.CANDIDATE_PAGE)
    public Result<PageData<SolutionCandidateVO>> candidatePage(@RequestBody SolutionPageForm request) {
        return Result.success(service.candidatePage(request));
    }

    @PostMapping("/sys/development/app-solution/candidateDetail")
    @SaCheckPermission(AppSolutionPermission.CANDIDATE_DETAIL)
    public Result<SolutionReviewVO> candidateDetail(@RequestBody SolutionIdForm request) {
        return Result.success(service.candidateDetail(request));
    }

    @PostMapping("/sys/development/app-solution/previewCandidate")
    @SaCheckPermission(AppSolutionPermission.PREVIEW_CANDIDATE)
    public Result<SolutionReviewVO> previewCandidate(@RequestBody SolutionReviewForm request) {
        return Result.success(service.previewCandidate(request));
    }

    @PostMapping("/sys/development/app-solution/saveCandidate")
    @SaCheckPermission(AppSolutionPermission.SAVE_CANDIDATE)
    public Result<SolutionReviewVO> saveCandidate(@RequestBody SolutionReviewForm request) {
        return Result.success(service.saveCandidate(request));
    }

    @PostMapping("/sys/development/app-solution/approveCandidate")
    @SaCheckPermission(AppSolutionPermission.APPROVE_CANDIDATE)
    public Result<SolutionReviewVO> approveCandidate(@RequestBody SolutionApproveForm request) {
        return Result.success(service.approveCandidate(request));
    }

    @PostMapping("/sys/development/app-solution/installCandidate")
    @SaCheckPermission({AppSolutionPermission.INSTALL_CANDIDATE, AppSolutionPermission.INSTALL})
    public Result<SolutionRunVO> installCandidate(@RequestBody SolutionCandidateInstallForm request) {
        return Result.success(installer.installCandidate(request));
    }

    @PostMapping("/sys/development/app-solution/discardCandidate")
    @SaCheckPermission(AppSolutionPermission.DISCARD_CANDIDATE)
    public Result<Boolean> discardCandidate(@RequestBody SolutionDiscardForm request) {
        return Result.success(service.discardCandidate(request));
    }
}
