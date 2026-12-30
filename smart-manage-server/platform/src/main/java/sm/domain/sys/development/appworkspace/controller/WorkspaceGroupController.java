package sm.domain.sys.development.appworkspace.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupDeleteForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupsForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMoveForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceAppVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceGroupVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceGroupController {
    private final WorkspaceGroupService service;

    @PostMapping("/sys/development/app-workspace/catalog")
    @SaCheckPermission(WorkspacePermission.CATALOG)
    public Result<List<WorkspaceAppVO>> catalog() {
        return Result.success(service.catalog());
    }

    @PostMapping("/sys/development/app-workspace/groups")
    @SaCheckPermission(WorkspacePermission.GROUPS)
    public Result<List<WorkspaceGroupVO>> groups(@RequestBody @Valid WorkspaceGroupsForm form) {
        return Result.success(service.groups(form.application()));
    }

    @PostMapping("/sys/development/app-workspace/saveGroup")
    @SaCheckPermission(WorkspacePermission.SAVE_GROUP)
    public Result<WorkspaceGroupVO> saveGroup(@RequestBody @Valid WorkspaceGroupSaveForm form) {
        return Result.success(service.saveGroup(form));
    }

    @PostMapping("/sys/development/app-workspace/deleteGroup")
    @SaCheckPermission(WorkspacePermission.DELETE_GROUP)
    public Result<Void> deleteGroup(@RequestBody @Valid WorkspaceGroupDeleteForm form) {
        service.deleteGroup(form);
        return Result.success();
    }

    @PostMapping("/sys/development/app-workspace/move")
    @SaCheckPermission(WorkspacePermission.MOVE)
    public Result<Void> move(@RequestBody @Valid WorkspaceMoveForm form) {
        service.move(form);
        return Result.success();
    }
}
