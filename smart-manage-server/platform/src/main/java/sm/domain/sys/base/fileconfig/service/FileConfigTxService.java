package sm.domain.sys.base.fileconfig.service;

import java.util.Objects;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.fileconfig.mapper.FileConfigMapper;
import sm.domain.sys.base.fileconfig.model.entity.FileConfigEntity;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.crypto.Sm4Cipher;

/**
 * 文件配置事务服务 —— 所有写操作在类级别事务中执行
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class FileConfigTxService {
    private final FileConfigMapper mapper;
    private final Sm4Cipher sm4Helper;

    public Long save(FileConfigSaveForm form) {
        FileConfigEntity entity;
        if (form.getId() != null) {
            entity = mapper.selectForUpdate(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "文件配置不存在");
            }
            if (form.getVersion() == null || !Objects.equals(entity.getVersion(), form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "文件配置已被其他用户修改，请刷新后重试");
            }
            // 先排他锁定单例，再用新语句读取文件，确保能看见刚结束的并发登记事务。
            if (!StorageLocation.of(entity).equals(StorageLocation.of(form)) && mapper.existsStoredObject()) {
                throw new BizException(ResultEnum.CONFIG_ERROR,
                        "系统仍有附件或文件制品，不能直接切换存储位置，请先完成迁移或清理");
            }
        } else {
            if (mapper.selectCount(null) > 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "文件配置为单例，不能重复新增");
            }
            entity = new FileConfigEntity();
        }
        entity.setStorageType(form.getStorageType());
        entity.setLocalDir(form.getLocalDir());
        entity.setFtpHost(form.getFtpHost());
        entity.setFtpPort(form.getFtpPort());
        entity.setFtpUsername(form.getFtpUsername());
        if (form.getFtpPassword() != null && !form.getFtpPassword().isBlank()) {
            entity.setFtpPasswordCipher(sm4Helper.encrypt(form.getFtpPassword()));
        }
        entity.setFtpDir(form.getFtpDir());
        entity.setFtpPassiveMode(form.getFtpPassiveMode());
        entity.setS3Endpoint(form.getS3Endpoint());
        entity.setS3Region(form.getS3Region());
        entity.setS3Bucket(form.getS3Bucket());
        entity.setS3AccessKey(form.getS3AccessKey());
        if (form.getS3SecretKey() != null && !form.getS3SecretKey().isBlank()) {
            entity.setS3SecretKeyCipher(sm4Helper.encrypt(form.getS3SecretKey()));
        }
        entity.setS3PathStyle(form.getS3PathStyle());
        if (form.getId() == null) {
            if (mapper.insert(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.DATA_CONFLICT, "数据已被其他用户修改");
            }
        }
        return entity.getId();
    }

}
