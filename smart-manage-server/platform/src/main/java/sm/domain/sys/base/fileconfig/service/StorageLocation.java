package sm.domain.sys.base.fileconfig.service;

import sm.domain.sys.base.fileconfig.model.entity.FileConfigEntity;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.storage.FileStorageConfig;

/** 只比较当前类型实际使用的对象定位字段，忽略未启用类型的历史值、凭据和连接选项。 */
record StorageLocation(String type, String endpoint, String root) {
    static StorageLocation of(FileConfigEntity entity) {
        return of(entity.getStorageType(), entity.getLocalDir(), entity.getFtpHost(), entity.getFtpDir(),
                entity.getS3Endpoint(), entity.getS3Bucket());
    }

    static StorageLocation of(FileConfigSaveForm form) {
        return of(form.getStorageType(), form.getLocalDir(), form.getFtpHost(), form.getFtpDir(),
                form.getS3Endpoint(), form.getS3Bucket());
    }

    static StorageLocation of(FileStorageConfig config) {
        return of(config.storageType(), config.localDir(), config.ftpHost(), config.ftpDir(),
                config.s3Endpoint(), config.s3Bucket());
    }

    private static StorageLocation of(String type, String localDir, String ftpHost, String ftpDir, String s3Endpoint, String s3Bucket) {
        if ("LOCAL".equalsIgnoreCase(type)) {
            return new StorageLocation("LOCAL", null, localDir);
        }
        if ("FTP".equalsIgnoreCase(type)) {
            return new StorageLocation("FTP", ftpHost, ftpDir == null || ftpDir.isBlank() ? null : ftpDir);
        }
        if ("S3".equalsIgnoreCase(type)) {
            return new StorageLocation("S3", s3Endpoint, s3Bucket);
        }
        throw new BizException(ResultEnum.CONFIG_ERROR, "不支持的文件存储类型");
    }
}
