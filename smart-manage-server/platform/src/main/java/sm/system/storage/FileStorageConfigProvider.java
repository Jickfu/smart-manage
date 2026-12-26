package sm.system.storage;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 为文件存储基础设施提供运行配置。 */
public interface FileStorageConfigProvider {

    FileStorageConfig getFileStorageConfig();

    /** 路由和写入之间可能发生切换，不能用其他类型的残留配置上传。 */
    default FileStorageConfig uploadConfig(String storageType) {
        FileStorageConfig config = getFileStorageConfig();
        if (!storageType.equalsIgnoreCase(config.storageType())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件存储类型已变更，请重试");
        }
        return config;
    }

    /** 在调用方登记事务内共享锁定原上传位置，位置已变化时拒绝登记。 */
    void lockUploadLocation(FileStorageConfig uploaded);
}
