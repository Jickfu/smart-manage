package sm.domain.sys.development.appsolution.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appsolution.constant.AppSolutionPermission;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionCatalogVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionDetailVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionInstalledVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class AppSolutionController {
    private final AppSolutionService service;
    private final SolutionInstallService installer;

    @PostMapping("/sys/development/app-solution/listPage")
    @SaCheckPermission(AppSolutionPermission.LIST_PAGE)
    public Result<PageData<SolutionVO>> listPage(@RequestBody SolutionPageForm request) {
        return Result.success(service.listPage(request));
    }

    @PostMapping("/sys/development/app-solution/detail")
    @SaCheckPermission(AppSolutionPermission.DETAIL)
    public Result<SolutionDetailVO> detail(@RequestBody SolutionIdForm request) {
        return Result.success(service.detail(request));
    }

    @PostMapping("/sys/development/app-solution/save")
    @SaCheckPermission(AppSolutionPermission.SAVE)
    public Result<SolutionDetailVO> save(@RequestBody SolutionSaveForm request) {
        return Result.success(service.save(request));
    }

    @PostMapping("/sys/development/app-solution/catalog")
    @SaCheckPermission(AppSolutionPermission.CATALOG)
    public Result<SolutionCatalogVO> catalog() {
        return Result.success(service.catalog());
    }

    @PostMapping("/sys/development/app-solution/publish")
    @SaCheckPermission(AppSolutionPermission.PUBLISH)
    public Result<SolutionDetailVO> publish(@RequestBody SolutionPublishForm request) {
        return Result.success(service.publish(request));
    }

    @PostMapping("/sys/development/app-solution/download")
    @SaCheckPermission(AppSolutionPermission.DOWNLOAD)
    public ResponseEntity<byte[]> download(@RequestBody SolutionDownloadForm request) {
        var file = service.download(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(Boolean.TRUE.equals(request.handover()) ? "text/plain;charset=UTF-8" : "application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename()).build().toString())
                .body(file.content());
    }

    @PostMapping("/sys/development/app-solution/plan")
    @SaCheckPermission(AppSolutionPermission.PLAN)
    public Result<SolutionPlanVO> plan(@RequestBody SolutionPlanForm request) {
        return Result.success(service.plan(request));
    }

    @PostMapping("/sys/development/app-solution/install")
    @SaCheckPermission(AppSolutionPermission.INSTALL)
    public Result<SolutionRunVO> install(@RequestBody SolutionInstallForm request) {
        return Result.success(installer.install(request));
    }

    @PostMapping("/sys/development/app-solution/installedPage")
    @SaCheckPermission(AppSolutionPermission.INSTALLED_PAGE)
    public Result<PageData<SolutionInstalledVO>> installedPage(@RequestBody SolutionPageForm request) {
        return Result.success(service.installedPage(request));
    }

    @PostMapping("/sys/development/app-solution/historyPage")
    @SaCheckPermission(AppSolutionPermission.HISTORY_PAGE)
    public Result<PageData<SolutionRunVO>> historyPage(@RequestBody SolutionPageForm request) {
        return Result.success(service.historyPage(request));
    }
}
