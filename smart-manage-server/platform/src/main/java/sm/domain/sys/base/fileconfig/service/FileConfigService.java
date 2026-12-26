package sm.domain.sys.base.fileconfig.service;

import java.util.List;
import java.util.Locale;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.fileconfig.converter.FileConfigConverter;
import sm.domain.sys.base.fileconfig.mapper.FileConfigMapper;
import sm.domain.sys.base.fileconfig.model.entity.FileConfigEntity;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.domain.sys.base.fileconfig.model.vo.FileConfigDetailVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.crypto.Sm4Cipher;
import sm.system.storage.FileStorageConfig;
import sm.system.storage.FileStorageConfigProvider;

/**
 * 文件配置服务
 *
 * @author Chekfu
 */
@Service
@RequiredArgsConstructor
public class FileConfigService implements FileStorageConfigProvider {
    private final FileConfigMapper mapper;
    private final FileConfigTxService txService;
    private final Sm4Cipher sm4Helper;
    private final FileConfigConverter converter;
    /** 单例管理页读取；配置缺失时返回待填写表单，允许管理员补建。 */
    public FileConfigDetailVO singleton() {
        List<FileConfigEntity> entityList = mapper.selectList(null);
        if (entityList.isEmpty()) {
            FileConfigDetailVO detail = new FileConfigDetailVO();
            detail.setStorageType("LOCAL");
            detail.setFtpPort(21);
            detail.setFtpPassiveMode(true);
            detail.setFtpPasswordConfigured(false);
            return detail;
        }
        FileConfigDetailVO detail = converter.toDetailVO(entityList.getFirst());
        detail.setLocationLocked(mapper.existsStoredObject());
        return detail;
    }

    /** 获取服务端内部使用的活跃配置，敏感字段不得通过 Controller 暴露。 */
    @Override
    public FileStorageConfig getFileStorageConfig() {
        List<FileConfigEntity> entityList = mapper.selectList(null);
        if (entityList.isEmpty()) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "文件存储未配置，请先在存储配置中保存配置");
        }
        FileConfigEntity entity = entityList.get(0);
        // 数据库是存储配置的唯一来源，禁止在配置不完整时使用隐式目录。
        if ("LOCAL".equalsIgnoreCase(entity.getStorageType())
                && (entity.getLocalDir() == null || entity.getLocalDir().isBlank())) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "本地存储目录未配置，请先在存储配置中填写目录");
        }
        String ftpPassword = !"FTP".equalsIgnoreCase(entity.getStorageType()) || entity.getFtpPasswordCipher() == null
                ? null
                : sm4Helper.decrypt(entity.getFtpPasswordCipher());
        String s3SecretKey = !"S3".equalsIgnoreCase(entity.getStorageType()) || entity.getS3SecretKeyCipher() == null
                ? null
                : sm4Helper.decrypt(entity.getS3SecretKeyCipher());
        return new FileStorageConfig(
                entity.getStorageType(), entity.getLocalDir(), entity.getFtpHost(), entity.getFtpPort(),
                entity.getFtpUsername(), ftpPassword, entity.getFtpDir(), entity.getFtpPassiveMode(),
                entity.getS3Endpoint(), entity.getS3Region(), entity.getS3Bucket(), entity.getS3AccessKey(),
                s3SecretKey, entity.getS3PathStyle());
    }

    @BizLog(value = "保存文件存储配置", recordRequest = false)
    @AdministratorOnly
    public Long save(FileConfigSaveForm form) {
        validateStorageConfig(form);
        form.setStorageType(form.getStorageType().toUpperCase(Locale.ROOT));
        return txService.save(form);
    }

    private void validateStorageConfig(FileConfigSaveForm form) {
        if ("LOCAL".equalsIgnoreCase(form.getStorageType())) {
            StorageInput.localDirectory(form.getLocalDir());
            return;
        }
        if ("S3".equalsIgnoreCase(form.getStorageType())) {
            if (form.getS3Endpoint() == null || form.getS3Endpoint().isBlank()
                    || form.getS3Region() == null || form.getS3Region().isBlank()
                    || form.getS3Bucket() == null || form.getS3Bucket().isBlank()
                    || form.getS3AccessKey() == null || form.getS3AccessKey().isBlank()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "S3 Endpoint、Region、Bucket 和 Access Key 不能为空");
            }
            StorageInput.s3Endpoint(form.getS3Endpoint());
            boolean secretConfigured = false;
            if (form.getId() != null) {
                FileConfigEntity existing = mapper.selectById(form.getId());
                secretConfigured = existing != null && existing.getS3SecretKeyCipher() != null;
            }
            if (!secretConfigured && (form.getS3SecretKey() == null || form.getS3SecretKey().isBlank())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "S3 Secret Key 不能为空");
            }
            return;
        }
        if (!"FTP".equalsIgnoreCase(form.getStorageType())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不支持的文件存储类型: " + form.getStorageType());
        }
        if (form.getFtpHost() == null || form.getFtpHost().isBlank()
                || form.getFtpPort() == null
                || form.getFtpUsername() == null || form.getFtpUsername().isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "FTP 主机、端口和用户名不能为空");
        }
        StorageInput.ftpDirectory(form.getFtpDir());
        boolean passwordConfigured = false;
        if (form.getId() != null) {
            FileConfigEntity existing = mapper.selectById(form.getId());
            passwordConfigured = existing != null && existing.getFtpPasswordCipher() != null;
        }
        if (!passwordConfigured && (form.getFtpPassword() == null || form.getFtpPassword().isBlank())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "FTP 密码不能为空");
        }
    }

    /** 只在登记短事务内锁住配置，物理上传不持锁。若管理员先完成切换，调用方须按上传时的位置补偿。 */
    @Override
    public void lockUploadLocation(FileStorageConfig uploaded) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("文件登记必须在事务内校验存储位置");
        }
        FileConfigEntity current = mapper.selectForShare();
        if (current == null || !StorageLocation.of(current).equals(StorageLocation.of(uploaded))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "文件上传期间存储位置发生变化，请重试");
        }
    }
}
