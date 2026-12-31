package sm.domain.sys.development.appworkspace.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupsForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceInitializationForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceInitializationVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceInitializationService;
import sm.domain.sys.development.billexchange.model.vo.BillImportResultVO;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceInitializationController {
    private final WorkspaceInitializationService service;

    @PostMapping("/sys/development/app-workspace/initialization")
    @SaCheckPermission(WorkspacePermission.INITIALIZE)
    public Result<WorkspaceInitializationVO> initialization(@RequestBody @Valid WorkspaceGroupsForm form) {
        return Result.success(service.plan(form.application()));
    }

    @PostMapping(value = "/sys/development/app-workspace/checkInitialization", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission(WorkspacePermission.INITIALIZE)
    public Result<BillImportResultVO> checkInitialization(@ModelAttribute @Valid WorkspaceInitializationForm form, @RequestParam("file") MultipartFile file) {
        return Result.success(service.preview(form, file));
    }

    @PostMapping(value = "/sys/development/app-workspace/initialize", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission(WorkspacePermission.INITIALIZE)
    public Result<BillImportResultVO> initialize(@ModelAttribute @Valid WorkspaceInitializationForm form, @RequestParam("file") MultipartFile file) {
        return Result.success(service.initialize(form, file));
    }
}
