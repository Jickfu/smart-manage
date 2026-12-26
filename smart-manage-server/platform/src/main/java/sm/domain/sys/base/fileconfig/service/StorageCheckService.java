package sm.domain.sys.base.fileconfig.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.fileconfig.model.form.FtpTestForm;
import sm.domain.sys.base.fileconfig.model.form.LocalTestForm;
import sm.domain.sys.base.fileconfig.model.form.S3TestForm;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.storage.FileStorageConfig;
import sm.system.storage.FtpFileStorageService;
import sm.system.storage.S3FileStorageService;

/** 只检查表单草稿，不将数据库凭据发往草稿地址，不保存配置或写入测试对象。 */
@Service
@RequiredArgsConstructor
public class StorageCheckService {
    private final FtpFileStorageService ftp;
    private final S3FileStorageService s3;

    @BizLog(value = "检查本地存储目录", recordRequest = false)
    @AdministratorOnly
    public String testLocal(LocalTestForm form) {
        Path directory = StorageInput.localDirectory(form.getLocalDir()).toAbsolutePath();
        Path existing = directory;
        while (existing != null && Files.notExists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null || !Files.isDirectory(existing) || !Files.isReadable(existing)
                || !Files.isWritable(existing) || !Files.isExecutable(existing)) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "本地目录或上级目录不可访问，请检查目录及读写权限");
        }
        return existing.equals(directory) ? "目录存在并具有读写权限，未写入文件" : "目录尚未创建，最近的上级目录具备读写权限，未创建目录或文件";
    }

    @BizLog(value = "测试 FTP 连接", recordRequest = false)
    @AdministratorOnly
    public String testFtp(FtpTestForm form) {
        StorageInput.ftpDirectory(form.getFtpDir());
        FileStorageConfig draft = new FileStorageConfig("FTP", null, form.getFtpHost(), form.getFtpPort(),
                form.getFtpUsername(), form.getFtpPassword(), form.getFtpDir(), form.getFtpPassiveMode(),
                null, null, null, null, null, null);
        try {
            ftp.checkConnection(draft);
            return "FTP 登录和目录访问成功，未测试文件传输";
        } catch (IOException | RuntimeException exception) {
            // 不回传远程服务原始响应，避免凭据或端点信息进入日志。
            throw new BizException(ResultEnum.CONFIG_ERROR, "FTP 检查失败，请核对连接参数、凭据和远程目录是否存在并可访问");
        }
    }

    @BizLog(value = "测试 S3 连接", recordRequest = false)
    @AdministratorOnly
    public String testS3(S3TestForm form) {
        StorageInput.s3Endpoint(form.getS3Endpoint());
        FileStorageConfig draft = new FileStorageConfig("S3", null, null, null, null, null, null, null,
                form.getS3Endpoint(), form.getS3Region(), form.getS3Bucket(), form.getS3AccessKey(),
                form.getS3SecretKey(), form.getS3PathStyle() == null || form.getS3PathStyle());
        try {
            s3.checkBucket(draft);
            return "S3 存储桶检查成功，未测试对象读写";
        } catch (RuntimeException exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "S3 检查失败，请核对连接参数、凭据和存储桶 HeadBucket 权限");
        }
    }
}
