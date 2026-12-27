package sm.domain.sys.base.fileartifact.controller;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import sm.domain.sys.base.fileartifact.service.FileArtifactDownloadClaim;
import sm.domain.sys.base.fileartifact.service.FileArtifactService;
import sm.system.form.IdForm;
import sm.system.storage.FileStoragePurpose;
import sm.system.storage.FileStorageServiceFactory;

@RestController
@RequiredArgsConstructor
public class FileArtifactController {
    private final FileArtifactService service;
    private final FileStorageServiceFactory storageFactory;

    @PostMapping("/sys/base/file-artifact/download")
    public ResponseEntity<StreamingResponseBody> download(@RequestBody @Valid IdForm form) {
        FileArtifactDownloadClaim claim = service.claim(form.getId());
        var entity = claim.artifact();
        StreamingResponseBody body = outputStream -> {
            // 到达登记长度后不再等待读取 EOF。FTP 关闭时仍可能抛错，不能重新开放已交付的凭据。
            long remaining = entity.getFileSize();
            boolean canRelease = true;
            try (var inputStream = storageFactory.getService(entity.getStorageType()).openStream(entity.getObjectKey())) {
                byte[] buffer = new byte[8192];
                while (remaining > 0) {
                    int length = inputStream.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (length < 0) {
                        throw new EOFException("文件制品内容不完整");
                    }
                    // 最后一段可能已被底层完整写出再报错，一次性凭据按交付结果不确定处理。
                    if (length == remaining && FileStoragePurpose.ONE_TIME_CREDENTIAL.name().equals(entity.getPurpose())) {
                        canRelease = false;
                    }
                    outputStream.write(buffer, 0, length);
                    remaining -= length;
                }
                canRelease = false;
                service.complete(claim);
            } catch (IOException | RuntimeException exception) {
                if (canRelease) {
                    service.releaseQuietly(claim, exception);
                }
                throw exception;
            }
        };
        String encodedName = java.net.URLEncoder.encode(entity.getOriginalName(), StandardCharsets.UTF_8).replace("+", "%20");
        // 制品可能包含一次性凭据，浏览器和中间代理均不得保存可重放的下载响应。
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(entity.getMimeType()))
                .contentLength(entity.getFileSize()).header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName).body(body);
    }
}
