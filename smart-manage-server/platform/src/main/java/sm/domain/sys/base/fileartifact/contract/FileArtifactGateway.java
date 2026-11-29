package sm.domain.sys.base.fileartifact.contract;

import java.time.Duration;

import sm.system.storage.FileStoragePurpose;

public interface FileArtifactGateway {
    FileArtifactReference create(FileStoragePurpose purpose, String originalName, String mimeType,
            byte[] content, Duration ttl, Integer maxDownloads);
}
