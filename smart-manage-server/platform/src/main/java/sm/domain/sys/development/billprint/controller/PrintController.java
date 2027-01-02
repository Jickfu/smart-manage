package sm.domain.sys.development.billprint.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.billprint.model.form.PrintForms;
import sm.domain.sys.development.billprint.model.vo.PrintDesignVO;
import sm.domain.sys.development.billprint.service.PrintDesignService;
import sm.domain.sys.development.billprint.service.PrintService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class PrintController {
    private final PrintService service;
    private final PrintDesignService designs;

    @PostMapping("/sys/development/app-workspace/printTemplates")
    @SaCheckPermission(WorkspacePermission.PRINT_TEMPLATES)
    public Result<List<PrintDesignVO>> printTemplates(@RequestBody PrintForms.Application request) {
        return Result.success(designs.list(request));
    }

    @PostMapping("/sys/development/app-workspace/savePrintTemplate")
    @SaCheckPermission(WorkspacePermission.SAVE_PRINT_TEMPLATE)
    public Result<PrintDesignVO> savePrintTemplate(@RequestBody PrintForms.Draft request) {
        return Result.success(designs.save(request));
    }

    @PostMapping("/sys/development/app-workspace/publishPrintTemplate")
    @SaCheckPermission(WorkspacePermission.PUBLISH_PRINT_TEMPLATE)
    public Result<PrintDesignVO> publishPrintTemplate(@RequestBody PrintForms.Publish request) {
        return Result.success(designs.publish(request));
    }

    @PostMapping("/sys/development/app-workspace/previewPrintTemplate")
    @SaCheckPermission(WorkspacePermission.PRINT_TEMPLATES)
    public ResponseEntity<byte[]> previewPrintTemplate(@RequestBody PrintForms.Draft request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).body(designs.preview(request));
    }

    @PostMapping("/sys/development/bill-print/choices")
    @SaCheckLogin
    public Result<List<PrintDesignVO.Choice>> choices(@RequestBody PrintForms.Source request) {
        return Result.success(service.choices(request));
    }

    @PostMapping("/sys/development/bill-print/generate")
    @SaCheckLogin
    public Result<FileArtifactReference> generate(@RequestBody PrintForms.Output request) {
        return Result.success(service.generate(request));
    }
}
