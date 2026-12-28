package sm.domain.workflow.process.flow.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.workflow.process.flow.constant.FlowPermission;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.BindingForm;
import sm.domain.workflow.process.flow.model.form.BindingHistoryForm;
import sm.domain.workflow.process.flow.model.form.DesignDeleteForm;
import sm.domain.workflow.process.flow.model.form.DesignForm;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.form.PublishForm;
import sm.domain.workflow.process.flow.model.form.ReleaseAuthorizationForm;
import sm.domain.workflow.process.flow.model.form.SimulationForm;
import sm.domain.workflow.process.flow.model.vo.BindingDetailVO;
import sm.domain.workflow.process.flow.model.vo.BindingHistoryVO;
import sm.domain.workflow.process.flow.model.vo.BindingPreviewVO;
import sm.domain.workflow.process.flow.model.vo.BindingVO;
import sm.domain.workflow.process.flow.model.vo.BusinessServiceVO;
import sm.domain.workflow.process.flow.model.vo.BusinessVO;
import sm.domain.workflow.process.flow.model.vo.DesignVO;
import sm.domain.workflow.process.flow.model.vo.ScriptPreviewVO;
import sm.domain.workflow.process.flow.model.vo.SimulationVO;
import sm.domain.workflow.process.flow.service.DesignService;
import sm.system.form.IdForm;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
@Tag(name = "流程设计与管理")
public class DesignController {
    private final DesignService service;

    @GetMapping("/workflow/process/design/businesses")
    @SaCheckPermission(value = {FlowPermission.DESIGN_LIST_PAGE, FlowPermission.MANAGEMENT_DETAIL}, mode = SaMode.OR)
    public Result<List<BusinessVO>> businesses() {
        return Result.success(service.businesses());
    }

    @PostMapping("/workflow/process/design/businessPage")
    @SaCheckPermission(value = {FlowPermission.DESIGN_LIST_PAGE, FlowPermission.MANAGEMENT_DETAIL}, mode = SaMode.OR)
    public Result<PageData<BusinessVO>> businessPage(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.businessPage(form));
    }

    @PostMapping("/workflow/process/design/servicePage")
    @SaCheckPermission(FlowPermission.DESIGN_LIST_PAGE)
    public Result<PageData<BusinessServiceVO>> servicePage(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.servicePage(form));
    }

    @PostMapping("/workflow/process/design/detail")
    @SaCheckPermission(FlowPermission.DESIGN_DETAIL)
    public Result<DesignVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/workflow/process/design/listPage")
    @SaCheckPermission(FlowPermission.DESIGN_LIST_PAGE)
    public Result<PageData<DesignVO>> designs(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.designs(form));
    }

    @PostMapping("/workflow/process/design/versions")
    @SaCheckPermission(FlowPermission.DESIGN_DETAIL)
    public Result<List<DesignVO>> versions(@RequestBody @Valid IdForm form) {
        return Result.success(service.versions(form.getId()));
    }

    @PostMapping("/workflow/process/design/simulate")
    @SaCheckPermission(FlowPermission.DESIGN_DETAIL)
    public Result<SimulationVO> simulate(@RequestBody @Valid SimulationForm form) {
        return Result.success(service.simulate(form));
    }

    @PostMapping("/workflow/process/design/tryScript")
    @SaCheckPermission(FlowPermission.DESIGN_SAVE)
    public Result<ScriptPreviewVO> tryScript(@RequestBody @Valid SimulationForm form) {
        return Result.success(service.tryScript(form));
    }

    @PostMapping("/workflow/process/management/simulate")
    @SaCheckPermission(FlowPermission.MANAGEMENT_DETAIL)
    public Result<BindingPreviewVO> simulateBinding(@RequestBody @Valid SimulationForm form) {
        return Result.success(service.simulateBinding(form));
    }

    @PostMapping("/workflow/process/design/authorize")
    @SaCheckPermission(FlowPermission.DESIGN_PUBLISH)
    public Result<Void> authorize(@RequestBody @Valid ReleaseAuthorizationForm form) {
        service.authorize(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/design/save")
    @SaCheckPermission(FlowPermission.DESIGN_SAVE)
    public Result<DesignVO> save(@RequestBody @Valid DesignForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/workflow/process/design/delete")
    @SaCheckPermission(FlowPermission.DESIGN_DELETE)
    public Result<Void> delete(@RequestBody @Valid DesignDeleteForm form) {
        service.delete(form);
        return Result.success();
    }

    @PostMapping("/workflow/process/design/publish")
    @SaCheckPermission(FlowPermission.DESIGN_PUBLISH)
    public Result<DesignVO> publish(@RequestBody @Valid PublishForm form) {
        return Result.success(service.publish(form));
    }

    @PostMapping("/workflow/process/management/listPage")
    @SaCheckPermission(FlowPermission.MANAGEMENT_LIST_PAGE)
    public Result<PageData<BindingVO>> bindings(@RequestBody @Valid FlowPageForm form) {
        return Result.success(service.bindings(form));
    }

    @PostMapping("/workflow/process/management/detail")
    @SaCheckPermission(FlowPermission.MANAGEMENT_DETAIL)
    public Result<BindingDetailVO> binding(@RequestBody @Valid IdForm form) {
        return Result.success(service.binding(form.getId()));
    }

    @PostMapping("/workflow/process/management/history")
    @SaCheckPermission(FlowPermission.MANAGEMENT_DETAIL)
    public Result<PageData<BindingHistoryVO>> bindingHistory(@RequestBody @Valid BindingHistoryForm form) {
        return Result.success(service.bindingHistory(form));
    }

    @PostMapping("/workflow/process/management/save")
    @SaCheckPermission(FlowPermission.MANAGEMENT_SAVE)
    public Result<BindingDetailVO> saveBinding(@RequestBody @Valid BindingForm form) {
        return Result.success(service.saveBinding(form));
    }

    @PostMapping("/workflow/process/management/enable")
    @SaCheckPermission(FlowPermission.MANAGEMENT_ENABLE)
    public Result<Void> enable(@RequestBody @Valid BindingEnableForm form) {
        service.enable(form);
        return Result.success();
    }
}
