package sm.domain.demo.office.travel.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.demo.office.common.model.vo.OfficeApplicationSummaryVO;
import sm.domain.demo.office.travel.constant.TravelPermission;
import sm.domain.demo.office.travel.model.form.TravelSaveForm;
import sm.domain.demo.office.travel.model.form.TravelSnapshotForm;
import sm.domain.demo.office.travel.model.form.TravelSubmitForm;
import sm.domain.demo.office.travel.model.vo.TravelDetailVO;
import sm.domain.demo.office.travel.service.TravelService;
import sm.system.form.IdForm;
import sm.system.form.PageForm;
import sm.system.response.PageData;
import sm.system.response.Result;
import sm.system.workflow.WorkflowSubmission;

@RestController
@RequiredArgsConstructor
@RequestMapping("/demo/office/travel")
public class TravelController {
    private final TravelService service;
    @PostMapping("/listPage")
    @SaCheckPermission(TravelPermission.LIST)
    public Result<PageData<TravelDetailVO>> listPage(@RequestBody @Valid PageForm form) {
        return Result.success(service.listPage(form));
    }

    @PostMapping("/home-summary")
    @SaCheckPermission(TravelPermission.LIST)
    public Result<OfficeApplicationSummaryVO> homeSummary() {
        return Result.success(service.homeSummary());
    }

    @PostMapping("/detail")
    @SaCheckPermission(TravelPermission.DETAIL)
    public Result<TravelDetailVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/save")
    @SaCheckPermission(TravelPermission.SAVE)
    public Result<Long> save(@RequestBody @Valid TravelSaveForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/submit")
    @SaCheckPermission(TravelPermission.SUBMIT)
    public Result<Long> submit(@RequestBody @Valid TravelSubmitForm form) {
        return Result.success(service.submit(form));
    }

    /** 审批人经工作流校验本轮任务权限，无须具备原单列表权限。 */
    @PostMapping("/approval-detail")
    public Result<TravelDetailVO> approvalDetail(@RequestBody @Valid TravelSnapshotForm form) {
        return Result.success(service.approvalDetail(form));
    }

    @PostMapping("/business-approval-detail")
    @SaCheckPermission(TravelPermission.DETAIL)
    public Result<TravelDetailVO> businessApprovalDetail(@RequestBody @Valid TravelSnapshotForm form) {
        return Result.success(service.businessApprovalDetail(form));
    }

    @PostMapping("/workflow-rounds")
    @SaCheckPermission(TravelPermission.DETAIL)
    public Result<List<WorkflowSubmission.Round>> rounds(@RequestBody @Valid IdForm form) {
        return Result.success(service.workflowRounds(form.getId()));
    }
}
