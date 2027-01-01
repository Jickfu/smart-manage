package sm.domain.sys.development.appworkspace.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.service.ApplicationReleaseService;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceReleaseController {
    private final ApplicationReleaseService service;

    @PostMapping("/sys/development/app-workspace/release/catalog")
    @SaCheckPermission(WorkspacePermission.RELEASE_PLAN)
    public Result<ApplicationReleaseVO.Catalog> catalog(@Valid @RequestBody ApplicationReleaseForm.Catalog form) {
        return Result.success(service.catalog(form));
    }

    @PostMapping("/sys/development/app-workspace/release/list")
    @SaCheckPermission(WorkspacePermission.RELEASE_PLAN)
    public Result<List<ApplicationReleaseVO.Summary>> list(@Valid @RequestBody ApplicationReleaseForm.ListPlans form) {
        return Result.success(service.list(form));
    }

    @PostMapping("/sys/development/app-workspace/release/open")
    @SaCheckPermission(WorkspacePermission.RELEASE_PLAN)
    public Result<ApplicationReleaseVO> open(@Valid @RequestBody ApplicationReleaseForm.Open form) {
        return Result.success(service.open(form));
    }

    @PostMapping("/sys/development/app-workspace/release/save")
    @SaCheckPermission(WorkspacePermission.SAVE_RELEASE_PLAN)
    public Result<ApplicationReleaseVO> save(@Valid @RequestBody ApplicationReleaseForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/sys/development/app-workspace/release/check")
    @SaCheckPermission(WorkspacePermission.SAVE_RELEASE_PLAN)
    public Result<ApplicationReleaseVO> check(@Valid @RequestBody ApplicationReleaseForm.Check form) {
        return Result.success(service.check(form));
    }

    @PostMapping("/sys/development/app-workspace/release/execute")
    @SaCheckPermission(WorkspacePermission.EXECUTE_RELEASE)
    public Result<ApplicationReleaseVO> execute(@Valid @RequestBody ApplicationReleaseForm.Execute form) {
        return Result.success(service.execute(form));
    }
}
