package sm.domain.sys.development.appworkspace.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceAppStatusForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupsForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceMenusVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceCatalogService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceCatalogController {
    private final WorkspaceCatalogService service;

    @PostMapping("/sys/development/app-workspace/createApp")
    @SaCheckPermission(WorkspacePermission.CREATE_APP)
    public Result<Long> createApp(@RequestBody @Valid AppSaveForm form) {
        return Result.success(service.create(form));
    }

    @PostMapping("/sys/development/app-workspace/changeStatus")
    @SaCheckPermission(WorkspacePermission.CHANGE_STATUS)
    public Result<Boolean> changeStatus(@RequestBody @Valid WorkspaceAppStatusForm form) {
        return Result.success(service.changeStatus(form));
    }

    @PostMapping("/sys/development/app-workspace/menus")
    @SaCheckPermission(WorkspacePermission.MENUS)
    public Result<WorkspaceMenusVO> menus(@RequestBody @Valid WorkspaceGroupsForm form) {
        return Result.success(service.menus(form.application()));
    }

    @PostMapping("/sys/development/app-workspace/saveMenus")
    @SaCheckPermission(WorkspacePermission.SAVE_MENUS)
    public Result<Void> saveMenus(@RequestBody @Valid WorkspaceMenusSaveForm form) {
        service.saveMenus(form);
        return Result.success();
    }

    @PostMapping("/sys/development/app-workspace/discardMenus")
    @SaCheckPermission(WorkspacePermission.SAVE_MENUS)
    public Result<Void> discardMenus(@RequestBody @Valid WorkspaceMenusCommandForm form) {
        service.discardMenus(form);
        return Result.success();
    }

    @PostMapping("/sys/development/app-workspace/applyMenus")
    @SaCheckPermission(WorkspacePermission.APPLY_MENUS)
    public Result<Void> applyMenus(@RequestBody @Valid WorkspaceMenusCommandForm form) {
        service.applyMenus(form);
        return Result.success();
    }
}
