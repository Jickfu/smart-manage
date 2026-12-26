package sm.domain.sys.base.permission.service;

import java.util.Objects;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.permission.model.entity.PermissionEntity;
import sm.domain.sys.base.permission.model.form.PermissionSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 权限事务服务 —— 所有写操作在类级别事务中执行
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class PermissionTxService {
    private final PermissionMapper mapper;
    private final FeatureReferenceService featureReferenceService;
    private final AppReferenceService appReferenceService;

    public Long save(PermissionSaveForm form) {
        if ((form.getAppId() == null) == (form.getFeatureId() == null)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择一个应用或功能作为权限归属");
        }
        PermissionEntity entity;
        if (form.getId() != null) {
            entity = mapper.selectForUpdate(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "权限不存在");
            }
            if (form.getVersion() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "修改权限时乐观锁版本号不能为空");
            }
            if (!Objects.equals(entity.getVersion(), form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "权限已被其他用户修改，请刷新后重试");
            }
            boolean ownerChanged = !Objects.equals(entity.getFeatureId(), form.getFeatureId()) || !Objects.equals(entity.getAppId(), form.getAppId());
            if (!Objects.equals(entity.getNumber(), form.getNumber())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "权限编码创建后不能修改");
            }
            if ("SYSTEM".equals(entity.getSource()) && ownerChanged) {
                throw new BizException(ResultEnum.PARAM_ERROR, "系统内置权限仅允许修改名称");
            }
            // 菜单绑定和角色新增授权都锁定权限行。持锁后重新检查引用，停用菜单也保留绑定关系。
            if (ownerChanged && mapper.hasMenuReference(entity.getId())) {
                throw new BizException(ResultEnum.FOREIGN_KEY_CONFLICT, "权限已被菜单引用，请先解除引用再调整归属");
            }
            if (ownerChanged && mapper.hasRoleReference(entity.getId())) {
                throw new BizException(ResultEnum.FOREIGN_KEY_CONFLICT, "权限已分配给角色，请先撤销角色授权再调整归属");
            }
        } else {
            entity = new PermissionEntity();
            entity.setSource("CUSTOM");
            entity.setNumber(form.getNumber());
        }
        entity.setName(form.getName());
        if (form.getFeatureId() != null) {
            featureReferenceService.require(form.getFeatureId());
        } else {
            appReferenceService.require(form.getAppId());
        }
        entity.setFeatureId(form.getFeatureId());
        entity.setAppId(form.getAppId());
        if (form.getId() == null) {
            if (mapper.insert(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) == 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "权限已被其他用户修改，请刷新后重试");
            }
        }
        return entity.getId();
    }

    public void deleteById(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "权限ID不能为空");
        }
        PermissionEntity entity = mapper.selectForUpdate(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "权限不存在");
        }
        if ("SYSTEM".equals(entity.getSource())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统内置权限不能删除");
        }
        if (mapper.deleteById(id) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "权限已被其他用户删除");
        }
    }
}
