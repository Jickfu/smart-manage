package sm.system.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import org.springframework.web.multipart.MultipartFile;

/**
 * 文件存储服务接口
 *
 * @author Chekfu
 */
public interface FileStorageService {

    /** 源流关闭失败时调用方拿不到上传结果，仍须按本次位置清理已经写入的对象。 */
    default FileStoreResult store(String subDir, MultipartFile file) throws IOException {
        FileStoreResult stored = null;
        try (InputStream inputStream = file.getInputStream()) {
            stored = store(subDir, file.getOriginalFilename(), file.getContentType(), file.getSize(), inputStream);
            return stored;
        } catch (IOException | RuntimeException failure) {
            if (stored != null) {
                stored.discardAfterFailure(failure);
            }
            throw failure;
        }
    }

    /** 存储由服务端生成的文件；目录必须由受控用途生成，调用方不得传入物理路径。 */
    FileStoreResult store(String subDir, String originalName, String contentType,
            long fileSize, InputStream inputStream) throws IOException;

    /** 删除文件 */
    void delete(String storedPath) throws IOException;

    /** 打开下载流；调用方必须关闭返回的流。 */
    InputStream openStream(String storedPath) throws IOException;

    /**
     * 生成已经完成业务授权后的短时直连地址。
     *
     * <p>仅私有对象存储可以实现；Local 和 FTP 返回 {@code null}，由受控下载接口代理文件流。</p>
     */
    default String createAuthorizedDownloadUrl(String storedPath) {
        return null;
    }

    /** 所有存储类型和附件元数据共用上传策略允许的小写后缀，原始文件名仅作展示。 */
    static String safeExtension(String originalName) {
        if (originalName == null || !originalName.contains(".")) {
            return "";
        }
        String extension = originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return extension.matches("[a-z0-9]{1,16}") ? "." + extension : "";
    }

    /** 获取存储类型标识 */
    String getType();
}
