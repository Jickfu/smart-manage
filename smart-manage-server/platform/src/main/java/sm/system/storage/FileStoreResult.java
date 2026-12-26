package sm.system.storage;

import java.io.Closeable;
import java.io.IOException;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 单次上传的结果。仅在本次登记或补偿期间持有，不将原配置暴露给业务方。 */
@AllArgsConstructor(staticName = "of")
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
}
