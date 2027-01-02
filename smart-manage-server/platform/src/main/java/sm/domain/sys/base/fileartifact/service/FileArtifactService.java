package sm.domain.sys.base.fileartifact.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.fileartifact.mapper.FileArtifactMapper;
import sm.domain.sys.base.fileartifact.model.entity.FileArtifactEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStoragePurpose;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;
import sm.system.storage.FileStoreResult;
import sm.system.storage.StorageDigestUtil;

/** 受管理文件制品入口，统一处理存储补偿、所有者、有效期和一次性下载。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class FileArtifactService implements FileArtifactGateway {
    private static final int CLEANUP_BATCH_SIZE = 200;
    private static final long DOWNLOAD_CLAIM_LEASE_HOURS = 1;
    private final FileArtifactMapper mapper;
    private final FileArtifactTxService txService;
    private final FileStorageServiceFactory storageFactory;
    private final CurrentOperatorProvider currentOperatorProvider;
    private org.springframework.beans.factory.ObjectProvider<sm.domain.sys.base.fileartifact.contract.OutputAccess> outputAccess;

    @org.springframework.beans.factory.annotation.Autowired
    void outputAccess(org.springframework.beans.factory.ObjectProvider<sm.domain.sys.base.fileartifact.contract.OutputAccess> policies) {
        this.outputAccess = policies;
    }

    @Override
    public FileArtifactReference create(FileStoragePurpose purpose, String originalName, String mimeType,
            byte[] content, Duration ttl, Integer maxDownloads) {
        PreparedFileArtifact prepared = prepare(purpose, originalName, mimeType, content, ttl, maxDownloads);
        FileArtifactReference registered;
        try {
            registered = txService.insert(prepared);
        } catch (RuntimeException exception) {
            discardQuietly(prepared, exception);
            throw exception;
        }
        prepared.stored().discardOnOuterRollback();
        return registered;
    }

    /** 只写物理对象，不登记数据库；用于和调用方业务事务组合。 */
    public PreparedFileArtifact prepare(FileStoragePurpose purpose, String originalName, String mimeType,
            byte[] content, Duration ttl, Integer maxDownloads) {
        Long ownerUserId = currentOperatorProvider.getCurrentUserIdOrNull();
        if (ownerUserId == null) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "未识别文件制品所有者");
        }
        FileStorageService storage = storageFactory.getService();
        FileStoreResult stored;
        try {
            stored = storage.store(purpose.prefix(), originalName, mimeType, content.length,
                    new ByteArrayInputStream(content));
        } catch (IOException exception) {
            log.warn("文件制品存储失败: purpose={}, errorType={}", purpose, exception.getClass().getName());
            throw new BizException(ResultEnum.CONFIG_ERROR, "文件制品存储失败，请检查存储配置");
        }
        return new PreparedFileArtifact(purpose, ownerUserId, originalName, storage.getType(), stored,
                mimeType, LocalDateTime.now().plus(ttl), maxDownloads);
    }

    public void discardQuietly(PreparedFileArtifact prepared, Throwable originalFailure) {
        try {
            prepared.stored().discard();
        } catch (IOException | RuntimeException cleanupException) {
            String keyHash = StorageDigestUtil.objectKeyHash(prepared.stored().getStoredPath());
            String errorType = cleanupException.getClass().getName();
            // 上层可能记录原始失败链，补偿异常不能附带物理目录或远端响应。
            originalFailure.addSuppressed(new IOException("制品补偿失败: keyHash=" + keyHash + ", errorType=" + errorType));
            log.warn("未登记文件制品补偿删除失败: purpose={}, keyHash={}, errorType={}",
                    prepared.purpose(), keyHash, errorType);
        }
    }

    /** 回查导入结果时只展示当前发起人仍可领取的制品。实际下载仍由 claim 原子校验。 */
    public List<FileArtifactReference> availableForCurrentUser(List<FileArtifactReference> references) {
        if (references.isEmpty()) {
            return List.of();
        }
        Long owner = currentOperatorProvider.getCurrentUserIdOrNull();
        if (owner == null) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "未识别文件制品所有者");
        }
        var ids = mapper.selectList(new LambdaQueryWrapper<FileArtifactEntity>()
                .select(FileArtifactEntity::getId)
                .in(FileArtifactEntity::getId, references.stream().map(FileArtifactReference::id).toList())
                .eq(FileArtifactEntity::getOwnerUserId, owner)
                .eq(FileArtifactEntity::getStatus, "ACTIVE")
                .gt(FileArtifactEntity::getExpiresAt, LocalDateTime.now()))
                .stream().map(FileArtifactEntity::getId).collect(java.util.stream.Collectors.toSet());
        return references.stream().filter(reference -> ids.contains(reference.id())).toList();
    }

    public FileArtifactDownloadClaim claim(Long id) {
        var claim = txService.claim(id, currentOperatorProvider.getCurrentUserIdOrNull(), java.util.UUID.randomUUID().toString());
        if (FileStoragePurpose.BUSINESS_OUTPUT.name().equals(claim.artifact().getPurpose())) {
            // 取得独占领取资格后、打开文件流之前按当前身份复核。授权失败须释放本次声明。
            try {
                var policy = outputAccess == null ? null : outputAccess.getIfAvailable();
                if (policy == null) {
                    throw new BizException(ResultEnum.PERMISSION_ERROR, "无法核实业务输出文件权限");
                }
                policy.authorize(id);
            } catch (RuntimeException denied) {
                releaseQuietly(claim, denied);
                throw denied;
            }
        }
        return claim;
    }

    public void complete(FileArtifactDownloadClaim claim) {
        txService.complete(claim);
    }

    public void releaseQuietly(FileArtifactDownloadClaim claim, Throwable transferFailure) {
        try {
            txService.release(claim);
        } catch (RuntimeException releaseFailure) {
            // 数据库异常可能带有声明令牌和存储定位，不能把异常原文并入传输异常或日志。
            String errorType = releaseFailure.getClass().getName();
            transferFailure.addSuppressed(new IllegalStateException("下载资格释放失败: errorType=" + errorType));
            log.warn("文件下载失败后的资格释放失败: id={}, errorType={}", claim.artifact().getId(), errorType);
        }
    }

    public int cleanupExpiredAndPending() {
        // 必须先独立提交失效状态，避免外层事务回滚后制品仍可领取但文件已删除。
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件制品清理不能在已有事务中执行");
        }
        LocalDateTime cutoff = LocalDateTime.now();
        // 固定本轮边界，异步响应保留传输窗口，超时声明仍按凭据和普通制品分别处置。
        LocalDateTime pendingBefore = cutoff.minusMinutes(10);
        LocalDateTime claimedBefore = cutoff.minusHours(DOWNLOAD_CLAIM_LEASE_HOURS);
        Long afterId = null;
        int failed = 0;
        while (true) {
            var candidates = mapper.selectCleanupBatch(cutoff, pendingBefore, claimedBefore, afterId, CLEANUP_BATCH_SIZE);
            for (FileArtifactEntity entity : candidates) {
                try {
                    cleanupCandidate(entity);
                } catch (IOException | RuntimeException exception) {
                    failed++;
                    log.warn("文件制品清理失败，等待重试: id={}, purpose={}, status={}, errorType={}", entity.getId(), entity.getPurpose(), entity.getStatus(), exception.getClass().getName());
                }
            }
            if (candidates.size() < CLEANUP_BATCH_SIZE) {
                return failed;
            }
            // 已处理记录会退出候选集，只推进扫描位置，失败记录留到下轮。
            afterId = candidates.getLast().getId();
        }
    }

    private void cleanupCandidate(FileArtifactEntity entity) throws IOException {
        if ("DOWNLOADING".equals(entity.getStatus())) {
            if (FileStoragePurpose.ONE_TIME_CREDENTIAL.name().equals(entity.getPurpose())) {
                // 一次性秘密的传输结果无法确认时失效，不得重新开放下载资格。
                txService.invalidateStaleClaim(entity);
            } else {
                txService.releaseStaleClaim(entity);
            }
            return;
        }
        // 过期扫描与下载声明可能交错。只有失效事务已提交，才允许删除对应的物理对象。
        if ("ACTIVE".equals(entity.getStatus()) && !txService.expire(entity)) {
            return;
        }
        if (FileStoragePurpose.BUSINESS_OUTPUT.name().equals(entity.getPurpose())) {
            // 文件制品仅软删除。复核条件含用户输入，不能依赖外键级联，也不能因存储故障长期保留。
            outputAccess.getObject().discard(entity.getId());
        }
        storageFactory.getService(entity.getStorageType()).delete(entity.getObjectKey());
        txService.markDeleted(entity);
    }
}
