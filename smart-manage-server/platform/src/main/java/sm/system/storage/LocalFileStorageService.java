package sm.system.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 本地对象键相对于配置根目录，数据库不保存 JVM 的工作目录或磁盘绝对路径。 */
@Component
@RequiredArgsConstructor
public class LocalFileStorageService implements FileStorageService {

    private final FileStorageConfigProvider configProvider;

    private Path root(FileStorageConfig config, boolean create) throws IOException {
        String dir = config.localDir();
        if (dir == null || dir.isBlank()) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "本地存储目录未配置，请先在存储配置中填写目录");
        }
        Path base = Path.of(dir);
        if (create) {
            Files.createDirectories(base);
        }
        return base.toRealPath();
    }

    private Path resolve(Path root, String key) throws IOException {
        // 只接受服务端生成的相对键，逐段核实已有目录，不能借符号链接或目录联接越出根目录。
        if (key == null || !key.matches("[a-zA-Z0-9_-]+(/[a-zA-Z0-9_-]+)*(\\.[a-zA-Z0-9]{1,16})?")) {
            throw new IOException("本地存储对象键无效");
        }
        Path target = root;
        for (Path part : Path.of(key)) {
            target = target.resolve(part);
            if (Files.isSymbolicLink(target) || (Files.exists(target) && !target.toRealPath().startsWith(root))) {
                throw new IOException("本地存储对象位置无效");
            }
        }
        return target;
    }

    @Override
    public FileStoreResult store(String subDir, String originalName, String contentType,
            long fileSize, InputStream inputStream) throws IOException {
        FileStorageConfig upload = configProvider.uploadConfig(getType());
        Path root = root(upload, true);
        String prefix = subDir == null || subDir.isEmpty() ? "" : subDir + "/";
        for (int attempt = 0; attempt < 3; attempt++) {
            String storedName = UUID.randomUUID() + FileStorageService.safeExtension(originalName);
            String key = prefix + storedName;
            Path target = resolve(root, key);
            Files.createDirectories(target.getParent());
            var result = FileStoreResult.of(storedName, key, fileSize, () -> configProvider.lockUploadLocation(upload),
                    () -> Files.deleteIfExists(resolve(root, key)));
            // 仅清理本次独占创建的文件，不能在创建失败时误删已有对象。
            java.io.OutputStream output;
            try {
                output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW);
            } catch (FileAlreadyExistsException collision) {
                continue;
            }
            try (output) {
                if (inputStream.transferTo(output) != fileSize) {
                    throw new IOException("本地存储写入长度与登记长度不一致");
                }
                return result;
            } catch (IOException | RuntimeException failure) {
                result.discardAfterFailure(failure);
                throw failure;
            }
        }
        throw new IOException("本地存储对象键重复，请重试");
    }

    @Override
    public void delete(String storedPath) throws IOException {
        if (storedPath == null) {
            return;
        }
        Files.deleteIfExists(resolve(root(configProvider.getFileStorageConfig(), false), storedPath));
    }

    @Override
    public InputStream openStream(String storedPath) throws IOException {
        Path path = resolve(root(configProvider.getFileStorageConfig(), false), storedPath);
        return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public String getType() {
        return "LOCAL";
    }
}
