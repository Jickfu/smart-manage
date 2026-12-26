package sm.domain.sys.base.user.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.constant.UserThemeColor;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.mapper.UserRoleMapper;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.entity.UserRoleEntity;
import sm.domain.sys.base.user.model.form.UserAssignmentForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.weakpassword.service.PasswordPolicyService;
import sm.system.exception.BizException;
import sm.system.helper.Argon2Helper;
import sm.system.response.ResultEnum;

/** 用户及任职的非事务写组件；事务边界由调用它的 TxService 持有。 */
@Component
@RequiredArgsConstructor
class UserWriter {
    private enum Source {
        MANAGEMENT, IMPORT, REGISTRATION
    }

    private final UserMapper mapper;
    private final UserRoleMapper userRoleMapper;
    private final UserAssignmentMapper userAssignmentMapper;
    private final OrgReferenceReader orgReferenceReader;
    private final PasswordPolicyService passwordPolicyService;

    /** 只返回受控说明，不把原始数据、任职或持久化异常写入导入报告。 */
    static final class OrganizationChanged extends BizException {
        static final String REASON = "任职组织编码或状态已变化，请核对后重新导入";

        OrganizationChanged() {
            super(ResultEnum.DATA_CONFLICT, REASON);
        }
    }

    List<Long> saveBatch(List<UserSaveForm> forms, Map<String, OrgReference> preflightOrgs) {
        // 导入各行可能按不同顺序修改同一批用户，先统一按主键锁定已有用户。
        List<Long> existingIds = forms.stream().map(UserSaveForm::getId).filter(Objects::nonNull).toList();
        if (!existingIds.isEmpty()) {
            mapper.selectForUpdate(existingIds);
        }
        Set<Long> orgIds = new HashSet<>();
        for (UserSaveForm form : forms) {
            orgIds.addAll(validateAssignments(form.getAssignments()));
        }
        // 预检与实际写入间可能发生改码。持锁复核原编码仍指向同一组织，整批通过后才允许写用户。
        if (!orgIds.isEmpty()) {
            var locked = orgReferenceReader.lockForAssignment(orgIds);
            for (Long orgId : orgIds) {
                var current = locked.get(orgId);
                var previous = current == null ? null : preflightOrgs.get(current.number());
                if (previous == null || !orgId.equals(previous.id()) || !current.enabled() || current.archived()) {
                    throw new OrganizationChanged();
                }
            }
        }
        List<Long> ids = new ArrayList<>();
        for (UserSaveForm form : forms) {
            ids.add(save(form, form.getId(), Source.IMPORT));
        }
        return ids;
    }

    Long save(UserSaveForm form, Long desiredId) {
        return save(form, desiredId, Source.MANAGEMENT);
    }

    Long register(UserSaveForm form) {
        return save(form, null, Source.REGISTRATION);
    }

    private Long save(UserSaveForm form, Long desiredId, Source source) {
        UserLifecyclePolicy.checkSave(form,
                form.getId() == null ? null : mapper.selectById(form.getId()));
        LambdaQueryWrapper<UserEntity> usernameCheck = new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, form.getUsername())
                .ne(form.getId() != null, UserEntity::getId, form.getId());
        if (mapper.selectCount(usernameCheck) > 0) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "用户名已存在");
        }
        LambdaQueryWrapper<UserEntity> numberCheck = new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getNumber, form.getNumber().trim())
                .ne(form.getId() != null, UserEntity::getId, form.getId());
        if (mapper.selectCount(numberCheck) > 0) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "工号已存在");
        }
        if (source != Source.IMPORT) {
            Set<Long> orgIds = validateAssignments(form.getAssignments());
            Set<Long> changed = new HashSet<>(orgIds);
            if (form.getId() != null && !changed.isEmpty()) {
                // 与启停和分配一样先固定用户，再核对数据库原值。历史组织只能原样保留，不能通过表单状态绕过校验。
                mapper.selectForUpdate(List.of(form.getId()));
                var original = userAssignmentMapper.selectList(new LambdaQueryWrapper<UserAssignmentEntity>()
                        .eq(UserAssignmentEntity::getUserId, form.getId())).stream()
                        .collect(java.util.stream.Collectors.toMap(UserAssignmentEntity::getOrgId, item -> item));
                for (UserAssignmentForm assignment : form.getAssignments()) {
                    var previous = original.get(assignment.getOrgId());
                    if (previous != null && Objects.equals(previous.getPosition(), assignment.getPosition().trim())
                            && Objects.equals(previous.getIsPrimary(), Boolean.TRUE.equals(assignment.getIsPrimary()))
                            && Objects.equals(previous.getIsOrgLeader(), Boolean.TRUE.equals(assignment.getIsOrgLeader()))) {
                        changed.remove(assignment.getOrgId());
                    }
                }
            }
            lockAssignmentOrganizations(orgIds, changed);
        }
        String normalizedEmail = UserLifecyclePolicy.normalizeEmail(form.getEmail());
        String normalizedPhone = UserLifecyclePolicy.normalizePhone(form.getPhone());
        assertContactUnique(normalizedEmail, normalizedPhone, form.getId());

        UserEntity entity;
        if (form.getId() != null) {
            entity = mapper.selectById(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
            }
            if (form.getVersion() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "修改用户时乐观锁版本号不能为空");
            }
            if (!Objects.equals(entity.getVersion(), form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "用户已被其他用户修改，请刷新后重试");
            }
        } else {
            entity = new UserEntity();
            entity.setId(desiredId);
        }

        entity.setUsername(form.getUsername());
        if (form.getId() != null && form.getPassword() != null && !form.getPassword().isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编辑用户不能修改密码，请使用重置密码");
        }
        if (form.getId() == null && form.getPassword() != null && !form.getPassword().isEmpty()) {
            passwordPolicyService.validate(form.getPassword(), form.getUsername());
            entity.setPassword(Argon2Helper.encode(form.getPassword()));
        }
        entity.setName(form.getName().trim());
        entity.setNumber(form.getNumber().trim());
        // 导入模板不维护头像，未填写的可选字段沿用原值。管理表单可显式清空。
        if (source != Source.IMPORT) {
            entity.setAvatarAttachmentId(form.getAvatarAttachmentId());
        }
        if (source != Source.IMPORT || form.getGender() != null) {
            entity.setGender(form.getGender());
        }
        if (source != Source.IMPORT || form.getBirthday() != null) {
            entity.setBirthday(form.getBirthday());
        }
        if (form.getEmail() != null && !Objects.equals(entity.getEmail(), normalizedEmail)) {
            entity.setEmail(normalizedEmail);
            entity.setEmailVerifiedAt(null);
        }
        if (form.getPhone() != null) {
            entity.setPhone(normalizedPhone);
        }
        if (form.getId() == null) {
            if (entity.getPassword() == null || entity.getPassword().isBlank()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "新增用户密码不能为空");
            }
            entity.setThemeColor(UserThemeColor.DEFAULT);
            entity.setPasswordReset(source != Source.REGISTRATION);
            if (source == Source.REGISTRATION) {
                entity.setEmailVerifiedAt(java.time.LocalDateTime.now());
            }
            entity.setEnabled(true);
            if (mapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) == 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "用户已被其他用户修改，请刷新后重试");
            }
        }
        replaceAssignments(entity.getId(), form.getAssignments(), source);
        return entity.getId();
    }

    void assertContactUnique(String email, String phone, Long excludedUserId) {
        if (email != null) {
            LambdaQueryWrapper<UserEntity> emailQuery = new LambdaQueryWrapper<UserEntity>()
                    .eq(UserEntity::getEmail, email)
                    .ne(excludedUserId != null, UserEntity::getId, excludedUserId);
            if (mapper.selectCount(emailQuery) > 0) {
                throw new BizException(ResultEnum.UNIQUE_CONFLICT, "邮箱已被其他账号使用");
            }
        }
        if (phone != null) {
            LambdaQueryWrapper<UserEntity> phoneQuery = new LambdaQueryWrapper<UserEntity>()
                    .eq(UserEntity::getPhone, phone)
                    .ne(excludedUserId != null, UserEntity::getId, excludedUserId);
            if (mapper.selectCount(phoneQuery) > 0) {
                throw new BizException(ResultEnum.UNIQUE_CONFLICT, "手机号已被其他账号使用");
            }
        }
    }

    private Set<Long> validateAssignments(List<UserAssignmentForm> assignments) {
        Set<Long> orgIds = new HashSet<>();
        int primaryCount = 0;
        for (UserAssignmentForm assignment : assignments) {
            if (!orgIds.add(assignment.getOrgId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "同一部门不能重复任职");
            }
            if (Boolean.TRUE.equals(assignment.getIsPrimary())) {
                primaryCount++;
            }
        }
        if (!assignments.isEmpty() && primaryCount != 1) {
            throw new BizException(ResultEnum.PARAM_ERROR, "存在任职时必须且只能设置一个主职");
        }
        return orgIds;
    }

    private void lockAssignmentOrganizations(Set<Long> orgIds, Set<Long> changed) {
        if (orgIds.isEmpty()) {
            return;
        }
        // 整体替换时，原样保留的任职也会触发外键检查。所有目标组织须一次按 ID 加锁，
        // 避免重插时反向等待批量停用。历史任职允许原样保留，仅校验新增或变更项是否可用。
        var locked = orgReferenceReader.lockForAssignment(orgIds);
        for (Long orgId : orgIds) {
            var org = locked.get(orgId);
            if (org == null || (changed.contains(orgId) && (!org.enabled() || org.archived()))) {
                throw new BizException(ResultEnum.PARAM_ERROR, "任职部门不存在或不可用");
            }
        }
    }

    private void replaceAssignments(Long userId, List<UserAssignmentForm> assignments, Source source) {
        Set<Long> nextOrgIds = new HashSet<>();
        for (UserAssignmentForm assignment : assignments) {
            nextOrgIds.add(assignment.getOrgId());
        }
        List<UserAssignmentEntity> previousAssignments = userAssignmentMapper.selectList(
                new LambdaQueryWrapper<UserAssignmentEntity>().eq(UserAssignmentEntity::getUserId, userId));
        Set<Long> removedOrgIds = new HashSet<>();
        Set<Long> previousLeaderOrgIds = new HashSet<>();
        for (UserAssignmentEntity previousAssignment : previousAssignments) {
            if (!nextOrgIds.contains(previousAssignment.getOrgId())) {
                removedOrgIds.add(previousAssignment.getOrgId());
            } else if (Boolean.TRUE.equals(previousAssignment.getIsOrgLeader())) {
                previousLeaderOrgIds.add(previousAssignment.getOrgId());
            }
        }
        // 任职和角色必须保持一致，避免重新任职时历史授权自动恢复。
        if (!removedOrgIds.isEmpty()) {
            // 账号保持启用，但持有旧任职上下文的会话必须重新登录。
            mapper.revokeCredentialsAfterAssignmentRemoval(userId);
            userRoleMapper.delete(new LambdaQueryWrapper<UserRoleEntity>()
                    .eq(UserRoleEntity::getUserId, userId).in(UserRoleEntity::getOrgId, removedOrgIds));
        }
        userAssignmentMapper.delete(new LambdaQueryWrapper<UserAssignmentEntity>()
                .eq(UserAssignmentEntity::getUserId, userId));
        for (UserAssignmentForm assignment : assignments) {
            UserAssignmentEntity entity = new UserAssignmentEntity();
            entity.setUserId(userId);
            entity.setOrgId(assignment.getOrgId());
            entity.setPosition(assignment.getPosition().trim());
            // 负责人留空按组织 ID 保留原身份，不能依赖新旧任职顺序。
            entity.setIsOrgLeader(source == Source.IMPORT && assignment.getIsOrgLeader() == null
                    ? previousLeaderOrgIds.contains(assignment.getOrgId())
                    : Boolean.TRUE.equals(assignment.getIsOrgLeader()));
            entity.setIsPrimary(Boolean.TRUE.equals(assignment.getIsPrimary()));
            if (userAssignmentMapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "用户任职保存失败");
            }
        }
    }
}
