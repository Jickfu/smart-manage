package sm.system.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.UUID;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.commons.net.ftp.FTPReply;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * FTP 文件存储实现
 *
 * @author Chekfu
 */
@Component
public class FtpFileStorageService implements FileStorageService {

    private final FileStorageConfigProvider configProvider;

    public FtpFileStorageService(FileStorageConfigProvider configProvider) {
        this.configProvider = configProvider;
    }

    private FileStorageConfig config() {
        return configProvider.getFileStorageConfig();
    }

    /** 只测试登录和已有根目录，不创建目录、文件，也不读取已保存的凭据。 */
    public void checkConnection(FileStorageConfig draft) throws IOException {
        disconnect(connect(draft, false));
    }

    private FTPClient connect(FileStorageConfig cfg, boolean createRoot) throws IOException {
        FTPClient ftp = createClient();
        try {
            ftp.setConnectTimeout(5000);
            ftp.setDefaultTimeout(10000);
            ftp.setDataTimeout(Duration.ofSeconds(30));
            ftp.connect(cfg.ftpHost(), cfg.ftpPort() != null ? cfg.ftpPort() : 21);
            if (!ftp.login(cfg.ftpUsername(), cfg.ftpPassword())) {
                throw new IOException("FTP 登录失败");
            }
            if (Boolean.TRUE.equals(cfg.ftpPassiveMode())) {
                ftp.enterLocalPassiveMode();
            }
            if (!ftp.setFileType(FTP.BINARY_FILE_TYPE)) {
                throw new IOException("FTP 二进制模式设置失败");
            }
            ftp.setBufferSize(1024 * 1024);
            if (cfg.ftpDir() != null && !cfg.ftpDir().isBlank()) {
                enterDirectory(ftp, cfg.ftpDir(), createRoot);
            }
            return ftp;
        } catch (IOException | RuntimeException exception) {
            disconnect(ftp);
            throw exception;
        }
    }

    /** 先直接进入已有目录。仅上传允许逐级创建，绝对路径必须从服务端根目录开始。 */
    private void enterDirectory(FTPClient ftp, String directory, boolean create) throws IOException {
        String path = directory.replace('\\', '/');
        String[] parts = path.split("/");
        for (String part : parts) {
            if (".".equals(part) || "..".equals(part)) {
                throw new IOException("FTP 目录不允许包含相对路径片段");
            }
        }
        if (ftp.changeWorkingDirectory(path)) {
            return;
        }
        if (!create || (path.startsWith("/") && !ftp.changeWorkingDirectory("/"))) {
            throw new IOException("FTP 目录不存在或无法进入");
        }
        for (String part : parts) {
            if (!part.isEmpty() && !ftp.changeWorkingDirectory(part)) {
                // 并发上传可能已经建好同名目录，以最终能否进入为准。
                ftp.makeDirectory(part);
                if (!ftp.changeWorkingDirectory(part)) {
                    throw new IOException("FTP 目录创建失败");
                }
            }
        }
    }

    /**
     * 允许测试替换 FTP 客户端，不暴露到业务调用层。
     */
    protected FTPClient createClient() {
        return new FTPClient();
    }

    private void disconnect(FTPClient ftp) {
        if (ftp != null && ftp.isConnected()) {
            try {
                ftp.logout();
            } catch (IOException ignored) {
                // 控制通道异常时仍需关闭底层连接。
            }
            try {
                ftp.disconnect();
            } catch (IOException ignored) {
                // 不覆盖上传、下载或删除的原始异常。
            }
        }
    }

    @Override
    public FileStoreResult store(String subDir, MultipartFile file) throws IOException {
        try (InputStream inputStream = file.getInputStream()) {
            return store(subDir, file.getOriginalFilename(), file.getContentType(), file.getSize(), inputStream);
        }
    }

    @Override
    public FileStoreResult store(String subDir, String originalName, String contentType,
            long fileSize, InputStream inputStream) throws IOException {
        String storedName = UUID.randomUUID() + FileStorageService.safeExtension(originalName);
        FileStorageConfig upload = configProvider.uploadConfig(getType());
        FTPClient ftp = connect(upload, true);
        try {
            if (subDir != null && !subDir.isEmpty()) {
                enterDirectory(ftp, subDir, true);
            }
            String remotePath = subDir != null && !subDir.isEmpty()
                    ? subDir + "/" + storedName
                    : storedName;
            if (!ftp.storeFile(storedName, inputStream)) {
                throw new IOException("FTP 上传失败: " + ftp.getReplyString());
            }
            return FileStoreResult.of(storedName, remotePath, fileSize,
                    () -> configProvider.lockUploadLocation(upload), () -> delete(upload, remotePath));
        } finally {
            disconnect(ftp);
        }
    }

    @Override
    public void delete(String storedPath) throws IOException {
        delete(config(), storedPath);
    }

    private void delete(FileStorageConfig location, String storedPath) throws IOException {
        if (storedPath == null) {
            return;
        }
        FTPClient ftp = connect(location, false);
        try {
            if (!ftp.deleteFile(storedPath)) {
                FTPFile[] remainingFiles = ftp.listFiles(storedPath);
                if (!FTPReply.isPositiveCompletion(ftp.getReplyCode()) || remainingFiles.length > 0) {
                    throw new IOException("FTP 文件删除失败: " + storedPath + ", " + ftp.getReplyString());
                }
                // 对象已不存在时按幂等删除成功处理，补偿任务可继续确认数据库状态。
            }
        } finally {
            disconnect(ftp);
        }
    }

    @Override
    public InputStream openStream(String storedPath) throws IOException {
        FTPClient ftp = connect(config(), false);
        InputStream inputStream;
        try {
            inputStream = ftp.retrieveFileStream(storedPath);
            if (inputStream == null) {
                throw new IOException("FTP 下载失败");
            }
        } catch (IOException | RuntimeException exception) {
            disconnect(ftp);
            throw exception;
        }
        return new FilterInputStream(inputStream) {
            @Override
            public void close() throws IOException {
                IOException failure = null;
                try {
                    super.close();
                    if (!ftp.completePendingCommand()) {
                        failure = new IOException("FTP 下载未正常完成: " + ftp.getReplyString());
                    }
                } catch (IOException exception) {
                    failure = exception;
                } finally {
                    disconnect(ftp);
                }
                if (failure != null) {
                    throw failure;
                }
            }
        };
    }

    @Override
    public String getType() {
        return "FTP";
    }
}
