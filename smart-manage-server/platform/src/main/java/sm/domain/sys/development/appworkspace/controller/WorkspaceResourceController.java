package sm.domain.sys.development.appworkspace.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceRelationForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceResourceService;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceResourceController {
    private final WorkspaceResourceService service;

    @PostMapping("/sys/development/app-workspace/listPage")
    @SaCheckPermission(WorkspacePermission.LIST_PAGE)
    public Result<PageData<WorkspaceResourceVO>> listPage(@Valid @RequestBody WorkspacePageForm request) {
        return Result.success(service.listPage(request));
    }

    @PostMapping("/sys/development/app-workspace/relations")
    @SaCheckPermission(WorkspacePermission.RELATIONS)
    public Result<List<WorkspaceResourceVO>> relations(@Valid @RequestBody WorkspaceRelationForm request) {
        return Result.success(service.relations(request));
    }
}
