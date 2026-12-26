package sm.domain.sys.base.fileartifact.contract;

import java.time.LocalDateTime;

import sm.system.storage.FileStoragePurpose;
import sm.system.storage.FileStoreResult;

/** 已写入物理存储、等待在业务数据库事务中登记的文件制品。 */
public record PreparedFileArtifact(
        FileStoragePurpose purpose,
        Long ownerUserId,
        String originalName,
        String storageType,
        FileStoreResult stored,
        String mimeType,
        LocalDateTime expiresAt,
        Integer maxDownloads) {
}
