package sm.system.storage;

import java.io.Closeable;
import java.io.IOException;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 单次上传的结果。仅在本次登记或补偿期间持有，不将原配置暴露给业务方。 */
@AllArgsConstructor(staticName = "of")
@Slf4j
public final class FileStoreResult {
    @Getter
    private final String storedName;
    @Getter
    private final String storedPath;
    @Getter
    private final long fileSize;
    private final Runnable locationCheck;
    private final Closeable compensation;

    public void lockUploadLocation() {
        locationCheck.run();
    }

    /** 只补偿上传时的那个对象，不能重新读取当前配置后误删另一个存储位置。 */
    public void discard() throws IOException {
        compensation.close();
    }

    /** 登记服务返回后若仍处在调用方事务中，只在确认回滚时补偿。提交结果未知时保留对象。 */
    public void discardOnOuterRollback() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    discardAfterFailure(null);
                }
            }
        });
    }

    /** 保留原始失败；存储异常可能携带完整路径，补偿诊断只附加摘要和类型。 */
    public void discardAfterFailure(Exception failure) {
        try {
            discard();
        } catch (IOException | RuntimeException cleanup) {
            String keyHash = StorageDigestUtil.objectKeyHash(storedPath);
            String errorType = cleanup.getClass().getName();
            if (failure != null) {
                failure.addSuppressed(new IOException("文件补偿删除失败: keyHash=" + keyHash + ", errorType=" + errorType));
            }
            log.error("文件写入失败且对象补偿删除失败: keyHash={}, errorType={}", keyHash, errorType);
        }
    }
}
