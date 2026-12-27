package sm.domain.sys.base.attachment.controller;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.model.form.AttachmentListForm;
import sm.domain.sys.base.attachment.model.form.AttachmentRemarkUpdateForm;
import sm.domain.sys.base.attachment.model.vo.AttachmentDownloadAccessVO;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.system.form.IdForm;
import sm.system.response.Result;
import sm.system.security.authorization.PersonalSessionAllowed;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;

/**
 * 附件管理
 *
 * @author Chekfu
 */
@RestController
@Tag(name = "附件管理", description = "附件上传/下载/删除接口")
@RequiredArgsConstructor
@Slf4j
public class AttachmentController {
    private final AttachmentService service;
    private final FileStorageServiceFactory storageFactory;

    @PersonalSessionAllowed
    @PostMapping("/sys/base/attachment/upload")
    @Operation(summary = "上传附件", description = "上传文件到临时目录")
    public Result<AttachmentReference> upload(@RequestParam("file") MultipartFile file,
            @RequestParam("bizType") String bizType) throws IOException {
        return Result.success(service.upload(file, bizType));
    }

    @PostMapping("/sys/base/attachment/promote")
    @Operation(summary = "提升附件", description = "将临时附件关联到业务单据并移出临时目录")
    public Result<String> promote(@Valid @RequestBody AttachmentPromoteCommand command) throws IOException {
        service.promote(command);
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/attachment/delete")
    @Operation(summary = "删除附件", description = "删除附件及其物理文件")
    public Result<String> delete(@RequestBody @Valid IdForm form,
            @RequestHeader(value = "X-Upload-Session", required = false) String uploadSessionId) throws IOException {
        service.delete(form.getId(), uploadSessionId);
        return Result.success();
    }

    @PostMapping("/sys/base/attachment/updateRemark")
    @Operation(summary = "更新附件备注", description = "更新附件在当前业务资源中的备注")
    public Result<AttachmentReference> updateRemark(
            @RequestBody @Valid AttachmentRemarkUpdateForm form,
            @RequestHeader(value = "X-Upload-Session", required = false) String uploadSessionId) {
        return Result.success(service.updateRemark(
                form.getId(), form.getBusinessAttachmentId(), form.getRemark(), uploadSessionId));
    }

    @PostMapping("/sys/base/attachment/listByBiz")
    @Operation(summary = "按业务查询附件", description = "根据业务类型和单据ID查询附件列表")
    public Result<List<AttachmentReference>> listByBiz(@Valid @RequestBody AttachmentListForm form) {
        return Result.success(service.listByBiz(form.getBizType(), form.getBizId()));
    }

    @PostMapping("/sys/base/attachment/download")
    @Operation(summary = "下载附件", description = "按附件ID下载文件")
    public ResponseEntity<StreamingResponseBody> download(@RequestBody @Valid IdForm form,
            @RequestHeader(value = "X-Upload-Session", required = false) String uploadSessionId) throws IOException {
        AttachmentEntity entity = service.requireDownloadableAttachment(form.getId(), uploadSessionId);
        FileStorageService storage = storageFactory.getService(entity.getStorageType());
        StreamingResponseBody body = outputStream -> {
            try (java.io.InputStream inputStream = storage.openStream(entity.getObjectKey())) {
                inputStream.transferTo(outputStream);
            }
        };
        String encodedName = URLEncoder.encode(entity.getOriginalName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType(
                        entity.getMimeType() != null ? entity.getMimeType() : "application/octet-stream"))
                .contentLength(entity.getFileSize())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encodedName)
                .body(body);
    }

    @PostMapping("/sys/base/attachment/preview")
    @Operation(summary = "预览附件", description = "按附件ID预览图片或 PDF")
    public ResponseEntity<StreamingResponseBody> preview(
            @RequestBody @Valid IdForm form,
            @RequestHeader(value = "X-Upload-Session", required = false) String uploadSessionId) throws IOException {
        AttachmentEntity entity = service.requirePreviewableAttachment(form.getId(), uploadSessionId);
        FileStorageService storage = storageFactory.getService(entity.getStorageType());
        StreamingResponseBody body = outputStream -> {
            try (java.io.InputStream inputStream = storage.openStream(entity.getObjectKey())) {
                inputStream.transferTo(outputStream);
            }
        };
        String encodedName = URLEncoder.encode(entity.getOriginalName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType(entity.getMimeType()))
                .contentLength(entity.getFileSize())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + encodedName)
                .body(body);
    }

    @PostMapping("/sys/base/attachment/downloadAccess")
    @Operation(summary = "获取附件下载方式", description = "完成对象权限校验后，为 S3 签发短时地址；其他存储由下载接口代理")
    public Result<AttachmentDownloadAccessVO> downloadAccess(
            @RequestBody @Valid IdForm form,
            @RequestHeader(value = "X-Upload-Session", required = false) String uploadSessionId, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Result.success(service.createDownloadAccess(form.getId(), uploadSessionId));
    }
}
