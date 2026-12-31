package sm.domain.sys.development.appworkspace.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceCompareForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceExtensionsForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceComparisonVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceInsightService;
import sm.domain.sys.development.appworkspace.service.WorkspaceReadinessService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceInsightController {
    private final WorkspaceInsightService service;
    private final WorkspaceReadinessService readiness;

    @PostMapping("/sys/development/app-workspace/readiness")
    @SaCheckPermission(WorkspacePermission.READINESS)
    public Result<WorkspaceReadinessVO> readiness(@Valid @RequestBody WorkspaceReadinessForm request) {
        return Result.success(readiness.inspect(request));
    }

    @PostMapping("/sys/development/app-workspace/compare")
    @SaCheckPermission(WorkspacePermission.RELATIONS)
    public Result<WorkspaceComparisonVO> compare(@Valid @RequestBody WorkspaceCompareForm request) {
        return Result.success(service.compare(request));
    }

    @PostMapping("/sys/development/app-workspace/extensions")
    @SaCheckPermission(WorkspacePermission.RELATIONS)
    public Result<WorkspaceExtensionsVO> extensions(@Valid @RequestBody WorkspaceExtensionsForm request) {
        return Result.success(service.extensions(request));
    }
}
