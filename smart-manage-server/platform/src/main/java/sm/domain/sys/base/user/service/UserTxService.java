package sm.domain.sys.base.user.service;

import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.common.constant.UserConstant;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.constant.UserThemeColor;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.mapper.UserRoleMapper;
import sm.domain.sys.base.user.model.Gender;
import sm.domain.sys.base.user.model.UserCredentialSnapshot;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.entity.UserRoleEntity;
import sm.domain.sys.base.user.model.form.CurrentUserAvatarForm;
import sm.domain.sys.base.user.model.form.UserRoleAssignmentSaveForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.weakpassword.service.PasswordPolicyService;
import sm.system.exception.BizException;
import sm.system.helper.Argon2Helper;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.util.EnabledCommandUtil;

/**
 * 用户事务服务 —— 所有写操作在类级别事务中执行
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class UserTxService {
    private final UserMapper mapper;
    private final UserRoleMapper userRoleMapper;
    private final UserAssignmentMapper userAssignmentMapper;
    private final OrgReferenceReader orgReferenceReader;
    private final CurrentUserContext currentUserContext;
    private final UserWriter userWriter;
    private final PasswordPolicyService passwordPolicyService;
    private final AttachmentGateway attachmentGateway;

    /** 新增/编辑用户 */
    public Long save(UserSaveForm form) {
        return save(form, form.getId());
    }

    /** 新增时允许上层预分配ID，供头像附件绑定使用。 */
    public Long save(UserSaveForm form, Long desiredId) {
        UserEntity previous = form.getId() == null ? null : lockUser(form.getId());
        UserLifecyclePolicy.checkSave(form, previous);
        Long avatarId = form.getAvatarAttachmentId();
        if (avatarId != null && (previous == null || !avatarId.equals(previous.getAvatarAttachmentId()))) {
            Map<Long, String> sessions = form.getAttachmentUploadSessions();
            promoteAvatar(avatarId, sessions == null ? null : sessions.get(avatarId), desiredId);
        }
        return userWriter.save(form, desiredId);
    }

    /** 用户保存、删除和授权统一先锁用户，再检查组织和关系。 */
    private UserEntity lockUser(Long userId) {
        List<UserEntity> targets = mapper.selectForUpdate(List.of(userId));
        if (targets.isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        return targets.getFirst();
    }

    public void renameCurrentUser(Long userId, String username, String password) {
        UserLifecyclePolicy.checkUsername(username);
        UserEntity user = mapper.selectById(userId);
        UserLifecyclePolicy.checkTarget(user);
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())
                || !Argon2Helper.verify(user.getPassword(), password)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "原密码不正确或账号不可用");
        }
        if (username.equals(user.getUsername())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "新用户名与当前用户名相同");
        }
        user.setUsername(username);
        try {
            // 版本条件阻止原密码校验后发生并发改密或禁用时继续改名。
            if (mapper.updateById(user) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变更，请重试");
            }
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "用户名已存在");
        }
    }

    /** 普通目标重置路径不得接收超级管理员，即使未来上层路由有误也必须拒绝。 */
    public String resetPassword(Long userId) {
        return resetPasswordTarget(userId, false);
    }

    /** 只能由独立 @AdministratorOnly 命令边界调用。 */
    public String resetAdministratorPassword(Long userId) {
        return resetPasswordTarget(userId, true);
    }

    private String resetPasswordTarget(Long userId, boolean administratorTarget) {
        UserEntity entity = mapper.selectById(userId);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        if (UserConstant.SUPER_ADMIN.equals(entity.getUsername()) != administratorTarget) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "目标用户不属于此凭据重置入口");
        }
        String password = passwordPolicyService.generate(entity.getUsername());
        entity.setPassword(Argon2Helper.encode(password));
        entity.setPasswordReset(true);
        if (mapper.updateById(entity) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请刷新后重试");
        }
        return password;
    }

    /** 使用一次性改单凭证设置正式密码。 */
    public void changeResetPassword(Long userId, Long expectedGeneration, String newPassword) {
        UserEntity entity = mapper.selectById(userId);
        if (entity == null || !Boolean.TRUE.equals(entity.getPasswordReset())
                || !Boolean.TRUE.equals(entity.getEnabled()) || expectedGeneration == null
                || !expectedGeneration.equals(entity.getCredentialGeneration())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "改密状态已失效，请重新登录");
        }
        passwordPolicyService.validate(newPassword, entity.getUsername());
        if (Argon2Helper.verify(entity.getPassword(), newPassword)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "新密码不能与临时密码相同");
        }
        if (mapper.changeResetPassword(userId, expectedGeneration, Argon2Helper.encode(newPassword)) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请重新登录");
        }
    }

    /** 只更新当前用户的个人主题配置，不允许借此修改其他资料。 */
    public void updateCurrentTheme(Long userId, String themeColor) {
        UserEntity entity = mapper.selectById(userId);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        entity.setThemeColor(UserThemeColor.normalizeRequired(themeColor));
        if (mapper.updateById(entity) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请刷新后重试");
        }
    }

    /** 只更新当前用户允许自行维护的基础资料。 */
    public void updateCurrentProfile(Long userId, String name, Gender gender, LocalDate birthday) {
        UserEntity entity = mapper.selectById(userId);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        entity.setName(name.trim());
        entity.setGender(gender);
        entity.setBirthday(birthday);
        if (mapper.updateById(entity) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请刷新后重试");
        }
    }

    /** 与后台编辑统一先锁用户再确认附件，旧窗口不得清除或覆盖后来设置的头像。 */
    public Long updateCurrentAvatar(Long userId, CurrentUserAvatarForm form) {
        Long previousAvatarId = lockUser(userId).getAvatarAttachmentId();
        if (!Objects.equals(previousAvatarId, form.expectedAvatarAttachmentId())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "头像已变化，请刷新后重试");
        }
        if (Objects.equals(previousAvatarId, form.avatarAttachmentId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "头像未发生变化");
        }
        if (form.avatarAttachmentId() != null) {
            promoteAvatar(form.avatarAttachmentId(), form.uploadSessionId(), userId);
        }
        // 锁查询只返回身份和原头像，更新完整用户行以保留可清空的其他个人资料。
        UserEntity entity = mapper.selectById(userId);
        entity.setAvatarAttachmentId(form.avatarAttachmentId());
        if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请刷新后重试");
        }
        return previousAvatarId;
    }

    /** 头像确认必须参加用户资料写事务，避免附件与用户记录分别提交。 */
    private void promoteAvatar(Long attachmentId, String uploadSessionId, Long userId) {
        if (uploadSessionId == null || uploadSessionId.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "新头像缺少上传会话");
        }
        AttachmentPromoteCommand command = new AttachmentPromoteCommand();
        command.setAttachmentIds(List.of(attachmentId));
        command.setBizType(UserResourceRegistration.RESOURCE_TYPE);
        command.setBizId(String.valueOf(userId));
        command.setUploadSessions(Map.of(attachmentId, uploadSessionId));
        try {
            attachmentGateway.promoteForAggregate(command);
        } catch (IOException exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "用户头像确认失败: " + exception.getMessage());
        }
    }

    /** 联系方式修改必须在同一事务内验证当前密码并写入，避免验证结果被重放。 */
    public void updateCurrentPhone(Long userId, String password, String phone) {
        UserEntity entity = mapper.selectById(userId);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        if (!Argon2Helper.verify(entity.getPassword(), password)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "密码不正确");
        }
        assertContactUnique(null, phone, userId);
        entity.setPhone(phone);
        try {
            if (mapper.updateById(entity) == 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请刷新后重试");
            }
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "手机号已被其他账号使用");
        }
    }

    /** 验证原密码后修改密码，避免已登录会话被用于静默接管账号。 */
    public void updateCurrentPassword(Long userId, String currentPassword, String newPassword) {
        UserEntity entity = mapper.selectById(userId);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        if (!Argon2Helper.verify(entity.getPassword(), currentPassword)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "原密码不正确");
        }
        passwordPolicyService.validate(newPassword, entity.getUsername());
        if (Argon2Helper.verify(entity.getPassword(), newPassword)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "新密码不能与原密码相同");
        }
        entity.setPassword(Argon2Helper.encode(newPassword));
        entity.setPasswordReset(false);
        if (mapper.updateById(entity) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请刷新后重试");
        }
    }

    /** 邮箱验证码已经在事务外原子消费，本事务只完成密码安全事件写入。 */
    public void updatePasswordByVerifiedEmail(UserCredentialSnapshot snapshot, String newPassword) {
        UserEntity entity = mapper.selectById(snapshot.userId());
        if (entity == null || entity.getEmailVerifiedAt() == null || !Boolean.TRUE.equals(entity.getEnabled())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "邮箱验证状态已变化，请重新获取验证码");
        }
        passwordPolicyService.validate(newPassword, entity.getUsername());
        if (Argon2Helper.verify(entity.getPassword(), newPassword)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "新密码不能与原密码相同");
        }
        // 最终 SQL 必须再次比较签发快照；事务外消费成功不等于此刻仍有改密权限。
        if (mapper.updatePasswordByVerifiedEmail(snapshot, Argon2Helper.encode(newPassword)) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请重新获取验证码");
        }
    }

    /** 验证码发送到新邮箱并成功消费后，才正式绑定并标记邮箱已验证。 */
    public void bindVerifiedEmail(UserCredentialSnapshot snapshot, String email) {
        String normalizedEmail = normalizeEmail(email);
        assertContactUnique(normalizedEmail, null, snapshot.userId());
        try {
            if (mapper.bindVerifiedEmail(snapshot, normalizedEmail) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "用户信息已变化，请重新验证邮箱");
            }
        } catch (DuplicateKeyException exception) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "邮箱已被其他账号使用");
        }
    }

    private void assertContactUnique(String email, String phone, Long excludedUserId) {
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

    private String normalizeEmail(String value) {
        if (value == null) {
            return null;
        }
        String normalizedValue = normalizeOptional(value);
        return normalizedValue == null ? null : normalizedValue.toLowerCase(Locale.ROOT);
    }

    public void updateEnabled(List<Long> ids, boolean enabled) {
        // 先固定用户行和主职关系，再共享锁定主职组织，避免与停用、封存交错通过校验。
        for (UserEntity target : mapper.selectForUpdate(ids)) {
            UserLifecyclePolicy.checkTarget(target);
        }
        if (!enabled && ids.contains(currentUserContext.getUserId())) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR, "不能禁用当前登录用户");
        }
        if (enabled) {
            validateEnabledUserAssignments(ids);
        }
        EnabledCommandUtil.update(mapper, UserEntity::getId, UserEntity::getEnabled, ids, enabled, "用户");
    }

    /** 启用有主职的账号前校验主职组织有效性；无任职的账号可以使用个人功能。 */
    private void validateEnabledUserAssignments(List<Long> userIds) {
        List<UserAssignmentEntity> primaryAssignments = userAssignmentMapper.selectList(
                new LambdaQueryWrapper<UserAssignmentEntity>()
                        .in(UserAssignmentEntity::getUserId, userIds)
                        .eq(UserAssignmentEntity::getIsPrimary, true));
        Set<Long> organizationIds = new HashSet<>();
        for (UserAssignmentEntity assignment : primaryAssignments) {
            organizationIds.add(assignment.getOrgId());
        }
        if (!organizationIds.isEmpty() && !orgReferenceReader.lockAvailableForAssignment(organizationIds)) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR, "用户主职组织不存在或不可用");
        }
    }

    /** 删除用户 */
    public void deleteById(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "用户ID不能为空");
        }
        UserEntity user = lockUser(id);
        UserLifecyclePolicy.checkTarget(user);
        // 不能删除自己
        if (id.equals(currentUserContext.getUserId())) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR, "不能删除当前登录用户");
        }
        // 等待用户行锁期间可能刚完成换头像。按锁定后的用户清理正式归属，回滚时保留原图。
        if (user.getAvatarAttachmentId() != null) {
            try {
                attachmentGateway.deleteForAggregate(UserResourceRegistration.RESOURCE_TYPE, String.valueOf(id));
            } catch (IOException exception) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "用户头像删除失败", exception);
            }
        }
        userRoleMapper.delete(new LambdaQueryWrapper<UserRoleEntity>()
                .eq(UserRoleEntity::getUserId, id));
        userAssignmentMapper.delete(new LambdaQueryWrapper<UserAssignmentEntity>()
                .eq(UserAssignmentEntity::getUserId, id));
        if (mapper.deleteById(id) == 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "用户不存在或已被删除");
        }
    }

    /** 全部任职组织的角色关系通过一个事务整体替换。 */
    public void saveRoleAssignment(UserRoleAssignmentSaveForm form) {
        // 空授权集合没有可锁的明细，以用户行串行化整体替换、任职移除和删除。
        lockUser(form.getUserId());
        List<UserAssignmentEntity> userAssignments = userAssignmentMapper.selectList(
                new LambdaQueryWrapper<UserAssignmentEntity>()
                        .eq(UserAssignmentEntity::getUserId, form.getUserId()));
        // 只有手工角色参与快照比对。即使任职下无角色也保留空集合，防止旧页面遗漏新增任职。
        Map<Long, Set<Long>> currentRoles = new HashMap<>();
        for (UserAssignmentEntity assignment : userAssignments) {
            currentRoles.put(assignment.getOrgId(), new HashSet<>());
        }
        for (var role : userRoleMapper.selectList(new LambdaQueryWrapper<UserRoleEntity>()
                .eq(UserRoleEntity::getUserId, form.getUserId()))) {
            Set<Long> assigned = currentRoles.get(role.getOrgId());
            if (assigned != null) {
                assigned.add(role.getRoleId());
            }
        }
        Set<Long> submittedOrgIds = new HashSet<>();
        Set<Long> submittedRoleIds = new HashSet<>();
        for (var assignment : form.getAssignments()) {
            if (!submittedOrgIds.add(assignment.getOrgId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "同一任职组织不能重复提交");
            }
            var expected = new HashSet<>(assignment.getExpectedRoleIds());
            if (!expected.equals(currentRoles.get(assignment.getOrgId()))) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "任职或角色已变更，请刷新核对后再保存");
            }
            if (new HashSet<>(assignment.getRoleIds()).size() != assignment.getRoleIds().size()) {
                throw new BizException(ResultEnum.PARAM_ERROR, "同一组织下不能重复分配角色");
            }
            submittedRoleIds.addAll(assignment.getRoleIds());
        }
        if (!submittedOrgIds.equals(currentRoles.keySet())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "任职已变更，请刷新核对后再保存");
        }
        if (!submittedRoleIds.isEmpty()
                && userRoleMapper.selectExistingRoleIds(submittedRoleIds).size() != submittedRoleIds.size()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "角色不存在或已被删除");
        }
        userRoleMapper.delete(new LambdaQueryWrapper<UserRoleEntity>()
                .eq(UserRoleEntity::getUserId, form.getUserId()));
        for (var assignment : form.getAssignments()) {
            for (Long roleId : assignment.getRoleIds()) {
                UserRoleEntity relation = new UserRoleEntity();
                relation.setUserId(form.getUserId());
                relation.setOrgId(assignment.getOrgId());
                relation.setRoleId(roleId);
                if (userRoleMapper.insert(relation) != 1) {
                    throw new BizException(ResultEnum.PERSISTENCE_ERROR, "用户角色关系写入失败");
                }
            }
        }
    }

    private String normalizeOptional(String value) {
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

}
