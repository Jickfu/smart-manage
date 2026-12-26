package sm.system.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 本地文件存储实现
 * <p>
 * 目录结构：
 * <pre>
 * {baseDir}/
 * ├── temp/ # 临时上传
 * ├── sys/ # 系统配置（界面配置图片等）
 * ├── biz/ # 业务单据
 * │ └── {bizType}/ # 不同业务类型
 * └── other/ # 其他
 * </pre>
 *
 * @author Chekfu
 */
@Component
@RequiredArgsConstructor
public class LocalFileStorageService implements FileStorageService {

    private final FileStorageConfigProvider configProvider;

    private String getBaseDir(FileStorageConfig config) {
        String dir = config.localDir();
        if (dir == null || dir.isBlank()) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "本地存储目录未配置，请先在存储配置中填写目录");
        }
        if (!dir.endsWith("/") && !dir.endsWith("\\")) {
            dir = dir + "/";
        }
        return dir;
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
        FileStorageConfig upload = configProvider.uploadConfig(getType());
        String dir = getBaseDir(upload) + subDir + "/";
        String ext = "";
        if (originalName != null && originalName.contains(".")) {
            ext = originalName.substring(originalName.lastIndexOf("."));
        }
        String storedName = UUID.randomUUID().toString() + ext;
        Path dirPath = Paths.get(dir);
        if (!Files.exists(dirPath)) {
            Files.createDirectories(dirPath);
        }
        Path filePath = dirPath.resolve(storedName);
        Files.copy(inputStream, filePath);
        return FileStoreResult.of(storedName, filePath.toString(), fileSize,
                () -> configProvider.lockUploadLocation(upload), () -> delete(filePath.toString()));
    }

    @Override
    public void delete(String storedPath) throws IOException {
        if (storedPath == null) {
            return;
        }
        Files.deleteIfExists(Paths.get(storedPath));
    }

    @Override
    public InputStream openStream(String storedPath) throws IOException {
        Path path = Paths.get(storedPath);
        return Files.newInputStream(path);
    }

    @Override
    public String getType() {
        return "LOCAL";
    }
}
