package sm.domain.sys.base.fileartifact.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.fileartifact.mapper.FileArtifactMapper;
import sm.domain.sys.base.fileartifact.model.entity.FileArtifactEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class FileArtifactTxService {
    private final FileArtifactMapper mapper;
    private final FileArtifactWriter writer;

    FileArtifactReference insert(PreparedFileArtifact prepared) {
        return writer.insert(prepared);
    }

    FileArtifactDownloadClaim claim(Long id, Long ownerUserId, String claimToken) {
        FileArtifactEntity entity = mapper.selectById(id);
        if (entity == null || !"ACTIVE".equals(entity.getStatus())
                || ownerUserId == null || !ownerUserId.equals(entity.getOwnerUserId())) {
            throw new BizException(ResultEnum.NOT_FOUND, "文件制品不存在或已失效");
        }
        if (!entity.getExpiresAt().isAfter(java.time.LocalDateTime.now())) {
            throw new BizException(ResultEnum.NOT_FOUND, "文件制品已过期");
        }
        entity.setStatus("DOWNLOADING");
        entity.setDownloadClaimToken(claimToken);
        entity.setDownloadClaimedAt(java.time.LocalDateTime.now());
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件制品状态已变化");
        }
        return new FileArtifactDownloadClaim(entity, claimToken);
    }

    void complete(FileArtifactDownloadClaim claim) {
        FileArtifactEntity entity = requireClaim(claim);
        entity.setDownloadCount(entity.getDownloadCount() + 1);
        finishClaim(entity, entity.getMaxDownloads() != null && entity.getDownloadCount() >= entity.getMaxDownloads()
                ? "PENDING_DELETE"
                : "ACTIVE");
    }

    void release(FileArtifactDownloadClaim claim) {
        finishClaim(requireClaim(claim), "ACTIVE");
    }

    void releaseStaleClaim(FileArtifactEntity entity) {
        finishClaim(entity, "ACTIVE");
    }

    /** 一次性秘密的传输结果不确定时失效制品，不恢复下载资格。 */
    void invalidateStaleClaim(FileArtifactEntity entity) {
        finishClaim(entity, "PENDING_DELETE");
    }

    private FileArtifactEntity requireClaim(FileArtifactDownloadClaim claim) {
        FileArtifactEntity entity = mapper.selectById(claim.artifact().getId());
        if (entity == null || !"DOWNLOADING".equals(entity.getStatus())
                || !claim.claimToken().equals(entity.getDownloadClaimToken())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件制品下载资格已变化");
        }
        return entity;
    }

    /** 状态、令牌和占用时间受同一条数据库约束保护，必须随版本一起原子更新。 */
    private void finishClaim(FileArtifactEntity entity, String status) {
        entity.setStatus(status);
        entity.setDownloadClaimToken(null);
        entity.setDownloadClaimedAt(null);
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件制品下载资格已变化");
        }
    }

    /** 和下载声明竞争同一版本。已有下载占用或其他节点先处理时，舍弃旧候选。 */
    boolean expire(FileArtifactEntity entity) {
        if (!"ACTIVE".equals(entity.getStatus()) || entity.getExpiresAt().isAfter(java.time.LocalDateTime.now())) {
            return false;
        }
        entity.setStatus("PENDING_DELETE");
        return mapper.updateById(entity) == 1;
    }

    void markDeleted(FileArtifactEntity entity) {
        entity.setStatus("DELETED");
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件制品删除状态已变化");
        }
    }
}
