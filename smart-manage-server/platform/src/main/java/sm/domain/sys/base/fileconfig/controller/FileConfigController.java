package sm.domain.sys.base.fileconfig.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.fileconfig.constant.FileConfigPermission;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.domain.sys.base.fileconfig.model.form.FtpTestForm;
import sm.domain.sys.base.fileconfig.model.form.LocalTestForm;
import sm.domain.sys.base.fileconfig.model.form.S3TestForm;
import sm.domain.sys.base.fileconfig.model.vo.FileConfigDetailVO;
import sm.domain.sys.base.fileconfig.service.FileConfigService;
import sm.domain.sys.base.fileconfig.service.StorageCheckService;
import sm.system.response.Result;

/**
 * 文件配置管理
 *
 * @author Chekfu
 */
@RestController
@Tag(name = "系统管理-存储配置", description = "文件存储配置管理接口")
@RequiredArgsConstructor
public class FileConfigController {
    private final FileConfigService service;
    private final StorageCheckService checkService;

    @GetMapping("/sys/base/file-config/singleton")
    @Operation(summary = "获取文件配置")
    @SaCheckPermission(FileConfigPermission.DETAIL)
    public Result<FileConfigDetailVO> singleton() {
        return Result.success(service.singleton());
    }

    @PostMapping("/sys/base/file-config/save")
    @Operation(summary = "保存文件配置")
    @SaCheckPermission(FileConfigPermission.SAVE)
    public Result<Long> save(@Valid @RequestBody FileConfigSaveForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/sys/base/file-config/test-ftp")
    @Operation(summary = "测试FTP连接", description = "使用表单中的FTP参数测试连接是否正常")
    @SaCheckPermission(FileConfigPermission.SAVE)
    public Result<String> testFtp(@Valid @RequestBody FtpTestForm form) {
        return Result.success(checkService.testFtp(form));
    }

    @PostMapping("/sys/base/file-config/test-local")
    @Operation(summary = "检查本地存储目录的访问权限")
    @SaCheckPermission(FileConfigPermission.SAVE)
    public Result<String> testLocal(@Valid @RequestBody LocalTestForm form) {
        return Result.success(checkService.testLocal(form));
    }

    @PostMapping("/sys/base/file-config/test-s3")
    @Operation(summary = "检查 S3 存储桶访问权限")
    @SaCheckPermission(FileConfigPermission.SAVE)
    public Result<String> testS3(@Valid @RequestBody S3TestForm form) {
        return Result.success(checkService.testS3(form));
    }
}
