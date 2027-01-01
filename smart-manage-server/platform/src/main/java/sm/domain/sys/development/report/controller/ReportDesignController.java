package sm.domain.sys.development.report.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.HomeDesignVO;
import sm.domain.sys.development.report.model.vo.ReportCatalogVO;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;
import sm.domain.sys.development.report.service.ReportDesignService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class ReportDesignController {
    private final ReportDesignService service;

    @PostMapping("/sys/development/app-workspace/reportCatalog")
    @SaCheckPermission(WorkspacePermission.REPORT_CATALOG)
    public Result<ReportCatalogVO> reportCatalog(@RequestBody ReportForms.Application form) {
        return Result.success(service.reportCatalog(form));
    }

    @PostMapping("/sys/development/app-workspace/report")
    @SaCheckPermission(WorkspacePermission.REPORT)
    public Result<ReportDesignVO> report(@RequestBody ReportForms.Open form) {
        return Result.success(service.report(form));
    }

    @PostMapping("/sys/development/app-workspace/saveReport")
    @SaCheckPermission(WorkspacePermission.SAVE_REPORT)
    public Result<ReportDesignVO> saveReport(@RequestBody ReportForms.Save form) {
        return Result.success(service.saveReport(form));
    }

    @PostMapping("/sys/development/app-workspace/publishReport")
    @SaCheckPermission(WorkspacePermission.PUBLISH_REPORT)
    public Result<ReportDesignVO> publishReport(@RequestBody ReportForms.Publish form) {
        return Result.success(service.publishReport(form));
    }

    @PostMapping("/sys/development/app-workspace/homeLayout")
    @SaCheckPermission(WorkspacePermission.HOME_LAYOUT)
    public Result<HomeDesignVO> homeLayout(@RequestBody ReportForms.Application form) {
        return Result.success(service.homeLayout(form));
    }

    @PostMapping("/sys/development/app-workspace/saveHomeLayout")
    @SaCheckPermission(WorkspacePermission.SAVE_HOME_LAYOUT)
    public Result<HomeDesignVO> saveHomeLayout(@RequestBody ReportForms.SaveHome form) {
        return Result.success(service.saveHomeLayout(form));
    }

    @PostMapping("/sys/development/app-workspace/publishHomeLayout")
    @SaCheckPermission(WorkspacePermission.PUBLISH_HOME_LAYOUT)
    public Result<HomeDesignVO> publishHomeLayout(@RequestBody ReportForms.PublishHome form) {
        return Result.success(service.publishHomeLayout(form));
    }
}
