package sm.domain.workflow.process.flow.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.workflow.process.flow.constant.FlowPermission;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.form.InterventionForm;
import sm.domain.workflow.process.flow.model.form.TaskCompleteForm;
import sm.domain.workflow.process.flow.model.form.TaskReassignForm;
import sm.domain.workflow.process.flow.model.form.WithdrawForm;
import sm.domain.workflow.process.flow.model.vo.EventVO;
import sm.domain.workflow.process.flow.model.vo.InstanceDetailVO;
import sm.domain.workflow.process.flow.model.vo.InstanceVO;
import sm.domain.workflow.process.flow.model.vo.NoticeVO;
import sm.domain.workflow.process.flow.model.vo.TaskVO;
import sm.domain.workflow.process.flow.service.RuntimeService;
import sm.system.form.IdForm;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
@Tag(name = "流程运行与任务办理")
public class RuntimeController {
    private final RuntimeService service;

    @PostMapping("/workflow/process/notice/listPage")
    @SaCheckPermission(FlowPermission.NOTICE_LIST_PAGE)
    public Result<PageData<NoticeVO>> notices(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.notices(form));
    }

    @PostMapping("/workflow/process/notice/retry")
    @SaCheckPermission(FlowPermission.NOTICE_RETRY)
    public Result<Void> retry(@RequestBody @Valid InterventionForm form) {
        service.retry(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/task/listPage")

    public Result<PageData<TaskVO>> personal(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.personal(form));
    }

    @PostMapping("/workflow/process/task/detail")

    public Result<InstanceDetailVO> personalDetail(@RequestBody @Valid IdForm form) {
        return Result.success(service.personalDetail(form.getId()));
    }

    @PostMapping("/workflow/process/task/complete")

    public Result<Void> complete(@RequestBody @Valid TaskCompleteForm form) {
        service.complete(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/task/withdraw")

    public Result<Void> withdraw(@RequestBody @Valid WithdrawForm form) {
        service.withdraw(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/instance/listPage")
    @SaCheckPermission(FlowPermission.INSTANCE_LIST_PAGE)
    public Result<PageData<InstanceVO>> instances(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.instances(form));
    }

    @PostMapping("/workflow/process/history/listPage")
    @SaCheckPermission(FlowPermission.HISTORY_LIST_PAGE)
    public Result<PageData<InstanceVO>> history(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.history(form));
    }

    @PostMapping("/workflow/process/instance/detail")
    @SaCheckPermission(FlowPermission.INSTANCE_DETAIL)
    public Result<InstanceDetailVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/workflow/process/instance/suspend")
    @SaCheckPermission(FlowPermission.INSTANCE_SUSPEND)
    public Result<Void> suspend(@RequestBody @Valid InterventionForm form) {
        service.suspend(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/instance/resume")
    @SaCheckPermission(FlowPermission.INSTANCE_RESUME)
    public Result<Void> resume(@RequestBody @Valid InterventionForm form) {
        service.resume(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/instance/terminate")
    @SaCheckPermission(FlowPermission.INSTANCE_TERMINATE)
    public Result<Void> terminate(@RequestBody @Valid InterventionForm form) {
        service.terminate(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/log/listPage")
    @SaCheckPermission(FlowPermission.LOG_LIST_PAGE)
    public Result<PageData<EventVO>> logs(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.logs(form));
    }

    @PostMapping("/workflow/process/task-monitor/listPage")
    @SaCheckPermission(FlowPermission.TASK_MONITOR_LIST_PAGE)
    public Result<PageData<TaskVO>> monitor(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.monitor(form));
    }

    @PostMapping("/workflow/process/task-monitor/reassign")
    @SaCheckPermission(FlowPermission.TASK_MONITOR_REASSIGN)
    public Result<Void> reassign(@RequestBody @Valid TaskReassignForm form) {
        service.reassign(form);
        return Result.success();
    }
}
