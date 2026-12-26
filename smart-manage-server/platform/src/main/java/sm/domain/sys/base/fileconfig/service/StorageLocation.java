package sm.domain.sys.base.fileconfig.service;

import sm.domain.sys.base.fileconfig.model.entity.FileConfigEntity;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.storage.FileStorageConfig;

/** 只比较当前类型实际使用的对象定位字段，忽略未启用类型的历史值、密码和连接选项。 */
record StorageLocation(String type, String endpoint, String root, String loginRootOwner) {
    static StorageLocation of(FileConfigEntity entity) {
        return of(entity.getStorageType(), entity.getLocalDir(), entity.getFtpHost(), entity.getFtpPort(), entity.getFtpDir(), entity.getFtpUsername(),
                entity.getS3Endpoint(), entity.getS3Bucket());
    }

    static StorageLocation of(FileConfigSaveForm form) {
        return of(form.getStorageType(), form.getLocalDir(), form.getFtpHost(), form.getFtpPort(), form.getFtpDir(), form.getFtpUsername(),
                form.getS3Endpoint(), form.getS3Bucket());
    }

    static StorageLocation of(FileStorageConfig config) {
        return of(config.storageType(), config.localDir(), config.ftpHost(), config.ftpPort(), config.ftpDir(), config.ftpUsername(),
                config.s3Endpoint(), config.s3Bucket());
    }

    private static StorageLocation of(String type, String localDir, String ftpHost, Integer ftpPort, String ftpDir, String ftpUsername, String s3Endpoint, String s3Bucket) {
        if ("LOCAL".equalsIgnoreCase(type)) {
            return new StorageLocation("LOCAL", null, localDir, null);
        }
        if ("FTP".equalsIgnoreCase(type)) {
            // 同一主机的不同端口可能指向不同服务。旧记录没有端口时按运行时默认值比较。
            String directory = ftpDir == null || ftpDir.isBlank() ? null : ftpDir.replace('\\', '/');
            // 空目录或相对目录以账号主目录为起点，此时用户名也决定文件位置，密码始终可以轮换。
            String loginRootOwner = directory != null && directory.startsWith("/") ? null : ftpUsername;
            return new StorageLocation("FTP", ftpHost + ":" + (ftpPort == null ? 21 : ftpPort), directory, loginRootOwner);
        }
        if ("S3".equalsIgnoreCase(type)) {
            return new StorageLocation("S3", s3Endpoint, s3Bucket, null);
        }
        throw new BizException(ResultEnum.CONFIG_ERROR, "不支持的文件存储类型");
    }
}
