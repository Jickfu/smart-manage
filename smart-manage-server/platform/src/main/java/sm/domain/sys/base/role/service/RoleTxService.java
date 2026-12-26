package sm.domain.sys.base.role.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.datascope.contract.RoleDataScopeParticipant;
import sm.domain.sys.base.datascope.model.DataScopeRuleSnapshot;
import sm.domain.sys.base.role.mapper.RoleDefaultMapper;
import sm.domain.sys.base.role.mapper.RoleMapper;
import sm.domain.sys.base.role.mapper.RolePermissionMapper;
import sm.domain.sys.base.role.model.entity.RoleEntity;
import sm.domain.sys.base.role.model.entity.RolePermissionEntity;
import sm.domain.sys.base.role.model.form.RoleDataScopeAssignForm;
import sm.domain.sys.base.role.model.form.RoleDefaultSaveForm;
import sm.domain.sys.base.role.model.form.RolePermissionAssignForm;
import sm.domain.sys.base.role.model.form.RoleSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 角色事务服务 —— 所有写操作在类级别事务中执行
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class RoleTxService {
    private static final int RELATION_BATCH_SIZE = 500;
    private final RoleMapper mapper;
    private final RoleDefaultMapper defaultMapper;
    private final RolePermissionMapper permissionMapper;
    private final RoleDataScopeParticipant dataScopeParticipant;

    public void setDefault(RoleDefaultSaveForm form) {
        var configuration = defaultMapper.selectForUpdate();
        if (configuration == null) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "默认角色配置缺失");
        }
        if (!Objects.equals(configuration.getVersion(), form.getVersion())
                || !Objects.equals(configuration.getRoleId(), form.getPreviousRoleId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "默认角色已发生变化，请刷新后重试");
        }
        if (form.getRoleId() != null && mapper.selectForUpdate(form.getRoleId()) == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "角色不存在");
        }
        if (Objects.equals(configuration.getRoleId(), form.getRoleId())) {
            return;
        }
        // 显式更新空值以支持取消；不得写入或删除任何手工用户角色关系。
        if (defaultMapper.updateRole(form.getRoleId(), form.getVersion()) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "默认角色已发生变化，请刷新后重试");
        }
    }

    public Long save(RoleSaveForm form) {
        // 检查角色编码唯一性
        LambdaQueryWrapper<RoleEntity> checkWrapper = new LambdaQueryWrapper<RoleEntity>()
                .eq(RoleEntity::getNumber, form.getNumber());
        if (form.getId() != null) {
            checkWrapper.ne(RoleEntity::getId, form.getId());
        }
        if (mapper.selectCount(checkWrapper) > 0) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "角色编码已存在");
        }

        RoleEntity entity;
        if (form.getId() != null) {
            entity = mapper.selectById(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "角色不存在");
            }
            if (form.getVersion() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "修改角色时乐观锁版本号不能为空");
            }
            if (!Objects.equals(entity.getVersion(), form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "角色已被其他用户修改，请刷新后重试");
            }
        } else {
            entity = new RoleEntity();
        }
        entity.setName(form.getName());
        entity.setNumber(form.getNumber());
        entity.setDescription(form.getDescription());
        // 角色资料保存不能修改数据权限；新角色从最小范围开始，后续仅由专用命令调整。
        if (form.getId() == null) {
            entity.setDefaultDataScope("SELF");
        }

        if (form.getId() == null) {
            if (mapper.insert(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) == 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "角色已被其他用户修改，请刷新后重试");
            }
        }
        return entity.getId();
    }

    public void deleteById(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "角色ID不能为空");
        }
        deleteByIds(java.util.List.of(id));
    }

    public void deleteByIds(java.util.List<Long> ids) {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(Objects::isNull)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "角色ID列表不能为空或包含空值");
        }
        // 与设置命令统一先锁配置，再按固定顺序锁角色；整批拒绝或整批提交。
        var configuration = defaultMapper.selectForUpdate();
        if (configuration == null) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "默认角色配置缺失");
        }
        if (configuration.getRoleId() != null && ids.contains(configuration.getRoleId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请先取消或切换默认角色，再删除该角色");
        }
        var roleIds = ids.stream().distinct().sorted().toList();
        for (Long roleId : roleIds) {
            if (mapper.selectForUpdate(roleId) == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "角色不存在");
            }
        }
        for (Long roleId : roleIds) {
            permissionMapper.delete(new LambdaQueryWrapper<RolePermissionEntity>()
                    .eq(RolePermissionEntity::getRoleId, roleId));
            if (mapper.deleteById(roleId) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "角色已被其他用户删除");
            }
        }
    }

    /** 权限关系通过独立命令整体替换，不与角色资料保存耦合。 */
    public void assignPermissions(RolePermissionAssignForm form) {
        lockAssignmentRole(form.getRoleId(), form.getExpectedDefaultRole());
        // 父行锁串行化写入；锁后再核对原集合，避免旧页面重新授予已撤销的权限。
        var currentIds = permissionMapper.selectPermissionIds(form.getRoleId());
        if (form.getExpectedPermissionIds() == null
                || !new HashSet<>(currentIds).equals(new HashSet<>(form.getExpectedPermissionIds()))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "角色权限已变化，请刷新核对后再保存");
        }
        // 检查增量，旧库已分配的管理员专属权限允许在此处逐项撤销。
        var targets = new HashSet<>(form.getPermissionIds());
        if (targets.size() != form.getPermissionIds().size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "同一权限不能重复分配");
        }
        var removed = currentIds.stream().filter(id -> !targets.contains(id)).toList();
        currentIds.forEach(targets::remove);
        var added = targets.stream().sorted().toList();
        for (int offset = 0; offset < added.size(); offset += RELATION_BATCH_SIZE) {
            var batch = added.subList(offset, Math.min(offset + RELATION_BATCH_SIZE, added.size()));
            var administratorFlags = permissionMapper.selectAdministratorFlagsForShare(batch);
            if (administratorFlags.size() != batch.size()) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "待分配的权限已不存在，请刷新核对后再保存");
            }
            if (administratorFlags.contains(true)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "管理员专属权限不能分配给角色");
            }
        }
        // 全量校验后只写差集，未发生变化的关联保留原始 ID 和创建信息。
        for (int offset = 0; offset < removed.size(); offset += RELATION_BATCH_SIZE) {
            var batch = removed.subList(offset, Math.min(offset + RELATION_BATCH_SIZE, removed.size()));
            int deleted = permissionMapper.delete(new LambdaQueryWrapper<RolePermissionEntity>()
                    .eq(RolePermissionEntity::getRoleId, form.getRoleId())
                    .in(RolePermissionEntity::getPermissionId, batch));
            if (deleted != batch.size()) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "角色权限已变化，请刷新核对后再保存");
            }
        }
        List<RolePermissionEntity> additions = new ArrayList<>();
        for (Long permissionId : added) {
            RolePermissionEntity permissionEntity = new RolePermissionEntity();
            permissionEntity.setRoleId(form.getRoleId());
            permissionEntity.setPermissionId(permissionId);
            additions.add(permissionEntity);
        }
        for (int offset = 0; offset < additions.size(); offset += RELATION_BATCH_SIZE) {
            var batch = additions.subList(offset, Math.min(offset + RELATION_BATCH_SIZE, additions.size()));
            if (permissionMapper.insertRelations(batch) != batch.size()) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "角色权限关系写入失败");
            }
        }
    }

    private RoleEntity lockAssignmentRole(Long roleId, Boolean expectedDefaultRole) {
        RoleEntity role = mapper.selectForUpdate(roleId);
        if (role == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "角色不存在");
        }
        // 设为默认角色也会锁定目标角色。此处只读配置，不能反向加锁导致死锁。
        if (!Objects.equals(defaultMapper.isDefaultRole(roleId), expectedDefaultRole)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "角色的默认继承状态已变化，请刷新核对后再保存");
        }
        return role;
    }

    public Integer assignDataScopes(RoleDataScopeAssignForm form) {
        RoleEntity role = lockAssignmentRole(form.getRoleId(), form.getExpectedDefaultRole());
        if (!Objects.equals(role.getVersion(), form.getVersion())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "角色已被其他用户修改，请刷新后重试");
        }
        var uniqueRules = new HashSet<String>();
        for (var ruleForm : form.getRules()) {
            String ruleKey = ruleForm.getResourceType() + "\u0000" + Objects.toString(ruleForm.getAction(), "");
            if (!uniqueRules.add(ruleKey)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "同一资源操作只能配置一条数据范围规则");
            }
        }
        role.setDefaultDataScope(form.getDefaultDataScope());
        if (mapper.updateById(role) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "角色已被其他用户修改");
        }

        var ruleSnapshots = new java.util.ArrayList<DataScopeRuleSnapshot>();
        for (var ruleForm : form.getRules()) {
            if ("CUSTOM_ORGS".equals(ruleForm.getScopeType()) && ruleForm.getOrgIds().isEmpty()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "自定义组织范围不能为空");
            }
            ruleSnapshots.add(new DataScopeRuleSnapshot(ruleForm.getResourceType(), ruleForm.getAction(),
                    ruleForm.getScopeType(), ruleForm.getOrgIds()));
        }
        dataScopeParticipant.replaceRoleRules(role.getId(), ruleSnapshots);
        return role.getVersion();
    }
}
