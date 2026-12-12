package sm.domain.sys.base.user.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.service.OrgReferenceService;
import sm.domain.sys.base.user.constant.UserThemeColor;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.mapper.UserRoleMapper;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.entity.UserRoleEntity;
import sm.domain.sys.base.user.model.form.UserAssignmentForm;
import sm.domain.sys.base.user.model.form.UserOrganizationRoleForm;
import sm.domain.sys.base.user.model.form.UserRoleAssignmentSaveForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.weakpassword.service.PasswordPolicyService;
import sm.system.helper.Argon2Helper;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserTxServiceTests {

    @Test
    void transactionOwnerPromotesAvatarBeforeSavingUser() throws Exception {
        AttachmentGateway attachmentGateway = mock(AttachmentGateway.class);
        UserWriter writer = mock(UserWriter.class);
        UserTxService service = new UserTxService(
                mock(UserMapper.class), mock(UserRoleMapper.class), mock(UserAssignmentMapper.class),
                mock(sm.domain.sys.base.org.contract.OrgReferenceReader.class), mock(CurrentUserContext.class),
                writer, mock(PasswordPolicyService.class), attachmentGateway);
        UserSaveForm form = new UserSaveForm();
        form.setUsername("avatar-user");
        form.setAvatarAttachmentId(20L);
        form.setAttachmentUploadSessions(java.util.Map.of(20L, "avatar-session"));

        service.save(form, 100L);

        ArgumentCaptor<AttachmentPromoteCommand> commandCaptor = ArgumentCaptor.forClass(AttachmentPromoteCommand.class);
        verify(attachmentGateway).promoteForAggregate(commandCaptor.capture());
        assertEquals(List.of(20L), commandCaptor.getValue().getAttachmentIds());
        assertEquals("sys.base.user-avatar", commandCaptor.getValue().getBizType());
        assertEquals("100", commandCaptor.getValue().getBizId());
        verify(writer).save(form, 100L);
    }

    @Test
    void delegatedResetCannotChangeAdministratorCredentials() {
        UserMapper mapper = mock(UserMapper.class);
        UserEntity administrator = new UserEntity();
        administrator.setId(1L);
        administrator.setUsername("administrator");
        when(mapper.selectById(1L)).thenReturn(administrator);
        when(mapper.updateById(any(UserEntity.class))).thenReturn(1);
        var context = mock(CurrentUserContext.class);
        var service = new UserTxService(mapper, mock(UserRoleMapper.class), mock(UserAssignmentMapper.class),
                new OrgReferenceService(mock(OrgMapper.class)), context, mock(UserWriter.class), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));

        var error = assertThrows(sm.system.exception.BizException.class, () -> service.resetPassword(1L));
        assertEquals(sm.system.response.ResultEnum.PERMISSION_ERROR.getCode(), error.getCode());
        verify(mapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    void currentPasswordMustMatchBeforePasswordCanBeChanged() {
        assertWrongPasswordRejected(service -> service.updateCurrentPassword(1L, "wrong-password", "new-password"));
    }

    @Test
    void currentPasswordMustMatchBeforeContactCanBeChanged() {
        assertWrongPasswordRejected(service -> service.updateCurrentPhone(1L, "wrong-password", "13800000000"));
    }

    private void assertWrongPasswordRejected(java.util.function.Consumer<UserTxService> command) {
        UserMapper userMapper = mock(UserMapper.class);
        UserEntity existing = new UserEntity();
        existing.setId(1L);
        existing.setPassword("encoded-password");
        when(userMapper.selectById(1L)).thenReturn(existing);
        UserTxService service = new UserTxService(
                userMapper, mock(UserRoleMapper.class), mock(UserAssignmentMapper.class),
                new OrgReferenceService(mock(OrgMapper.class)), mock(CurrentUserContext.class), mock(UserWriter.class), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));

        try (MockedStatic<Argon2Helper> argon2Helper = mockStatic(Argon2Helper.class)) {
            var error = assertThrows(sm.system.exception.BizException.class, () -> command.accept(service));
            assertEquals(sm.system.response.ResultEnum.PARAM_ERROR.getCode(), error.getCode());
            argon2Helper.verify(() -> Argon2Helper.verify("encoded-password", "wrong-password"));
            verify(userMapper, never()).updateById(any(UserEntity.class));
        }
    }

    @Test
    void currentProfileOnlyUpdatesSelfMaintainableFields() {
        UserMapper userMapper = mock(UserMapper.class);
        UserEntity existing = new UserEntity();
        existing.setId(1L);
        existing.setUsername("unchanged-user");
        existing.setAvatarAttachmentId(20L);
        when(userMapper.selectById(1L)).thenReturn(existing);
        when(userMapper.updateById(existing)).thenReturn(1);
        UserTxService service = new UserTxService(
                userMapper, mock(UserRoleMapper.class), mock(UserAssignmentMapper.class),
                new OrgReferenceService(mock(OrgMapper.class)), mock(CurrentUserContext.class), mock(UserWriter.class), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));

        service.updateCurrentProfile(1L, " 新姓名 ", null, null);

        assertEquals("新姓名", existing.getName());
        assertEquals(20L, existing.getAvatarAttachmentId());
        assertEquals("unchanged-user", existing.getUsername());
        verify(userMapper).updateById(existing);
    }

    @Test
    void assignmentsRequireExactlyOnePrimaryPosition() {
        UserMapper userMapper = mock(UserMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        OrgReferenceService orgReferenceService = new OrgReferenceService(mock(OrgMapper.class));
        when(userMapper.selectCount(any())).thenReturn(0L);
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(CurrentUserContext.class),
                new UserWriter(userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(PasswordPolicyService.class)), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserSaveForm form = newUserForm();
        form.setAssignments(List.of(assignment(10L, false), assignment(11L, false)));

        assertThrows(sm.system.exception.BizException.class, () -> service.save(form));
    }

    @Test
    void sameOrganizationCannotAppearTwice() {
        UserMapper userMapper = mock(UserMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        OrgReferenceService orgReferenceService = new OrgReferenceService(mock(OrgMapper.class));
        when(userMapper.selectCount(any())).thenReturn(0L);
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(CurrentUserContext.class),
                new UserWriter(userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(PasswordPolicyService.class)), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserSaveForm form = newUserForm();
        form.setAssignments(List.of(assignment(10L, true), assignment(10L, false)));

        assertThrows(sm.system.exception.BizException.class, () -> service.save(form));
    }

    @Test
    void ordinaryUsernameCanBeChangedWithCurrentVersion() {
        UserMapper userMapper = mock(UserMapper.class);
        UserEntity existing = new UserEntity();
        existing.setId(1L);
        existing.setUsername("original-user");
        existing.setVersion(0);
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.selectById(1L)).thenReturn(existing);
        when(userMapper.selectForUpdate(List.of(1L))).thenReturn(List.of(existing));
        when(userMapper.updateById(existing)).thenReturn(1);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        OrgReferenceService orgReferenceService = new OrgReferenceService(mock(OrgMapper.class));
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(CurrentUserContext.class),
                new UserWriter(userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(PasswordPolicyService.class)), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserSaveForm form = new UserSaveForm();
        form.setId(1L);
        form.setVersion(0);
        form.setUsername("renamed-user");
        form.setName("用户");
        form.setNumber("U001");

        assertEquals(1L, service.save(form));
        assertEquals("renamed-user", existing.getUsername());
        verify(userMapper).updateById(existing);
    }

    @Test
    void newUserUsesDefaultThemeAndMustChangeInitialPassword() {
        UserMapper userMapper = mock(UserMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        OrgReferenceService orgReferenceService = new OrgReferenceService(mock(OrgMapper.class));
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(CurrentUserContext.class),
                new UserWriter(userMapper, userRoleMapper, userAssignmentMapper, orgReferenceService, mock(PasswordPolicyService.class)), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserSaveForm form = new UserSaveForm();
        form.setUsername("new-user");
        form.setPassword("InitialPassword1!");
        form.setName("新用户");
        form.setNumber("U002");
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.insert(any(UserEntity.class))).thenReturn(1);

        service.save(form);

        ArgumentCaptor<UserEntity> entityCaptor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(entityCaptor.capture());
        UserEntity saved = entityCaptor.getValue();
        assertEquals(UserThemeColor.DEFAULT, saved.getThemeColor());
        assertTrue(saved.getPasswordReset());
        assertTrue(saved.getEnabled());
    }

    @Test
    void enableRejectsMissingUser() {
        UserTxService service = new UserTxService(
                mock(UserMapper.class), mock(UserRoleMapper.class), mock(UserAssignmentMapper.class),
                new OrgReferenceService(mock(OrgMapper.class)), mock(CurrentUserContext.class), mock(UserWriter.class), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));

        assertThrows(sm.system.exception.BizException.class,
                () -> service.updateEnabled(List.of(10L), true));
    }

    @Test
    void roleAssignmentReplacesAllExplicitOrganizationRoles() {
        UserMapper userMapper = mock(UserMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
        when(userMapper.selectForUpdate(List.of(10L))).thenReturn(List.of(new UserEntity()));
        UserAssignmentEntity firstAssignment = new UserAssignmentEntity();
        firstAssignment.setOrgId(20L);
        UserAssignmentEntity secondAssignment = new UserAssignmentEntity();
        secondAssignment.setOrgId(21L);
        when(userAssignmentMapper.selectList(any())).thenReturn(List.of(firstAssignment, secondAssignment));
        when(userRoleMapper.selectExistingRoleIds(any())).thenReturn(List.of(30L, 31L, 32L));
        when(userRoleMapper.insert(any(UserRoleEntity.class))).thenReturn(1);
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper,
                new OrgReferenceService(mock(OrgMapper.class)), currentUserContext, mock(UserWriter.class), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserRoleAssignmentSaveForm form = new UserRoleAssignmentSaveForm();
        form.setUserId(10L);
        form.setAssignments(List.of(organizationRoles(20L, 30L, 31L), organizationRoles(21L, 32L)));

        service.saveRoleAssignment(form);

        ArgumentCaptor<UserRoleEntity> relationCaptor = ArgumentCaptor.forClass(UserRoleEntity.class);
        verify(userRoleMapper, org.mockito.Mockito.times(3)).insert(relationCaptor.capture());
        assertEquals(List.of(20L, 20L, 21L), relationCaptor.getAllValues().stream()
                .map(UserRoleEntity::getOrgId).toList());
        verify(currentUserContext, never()).getOrgId();
    }

    @Test
    void roleAssignmentRejectsOrganizationOutsideUserAssignments() {
        UserMapper userMapper = mock(UserMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        when(userMapper.selectForUpdate(List.of(10L))).thenReturn(List.of(new UserEntity()));
        UserAssignmentEntity assignment = new UserAssignmentEntity();
        assignment.setOrgId(20L);
        when(userAssignmentMapper.selectList(any())).thenReturn(List.of(assignment));
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper,
                new OrgReferenceService(mock(OrgMapper.class)), mock(CurrentUserContext.class), mock(UserWriter.class), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserRoleAssignmentSaveForm form = new UserRoleAssignmentSaveForm();
        form.setUserId(10L);
        form.setAssignments(List.of(organizationRoles(99L, 30L)));

        var error = assertThrows(sm.system.exception.BizException.class, () -> service.saveRoleAssignment(form));
        assertEquals(sm.system.response.ResultEnum.DATA_CONFLICT.getCode(), error.getCode());
        form.setAssignments(List.of());
        var omitted = assertThrows(sm.system.exception.BizException.class, () -> service.saveRoleAssignment(form));
        assertEquals(sm.system.response.ResultEnum.DATA_CONFLICT.getCode(), omitted.getCode());
        verify(userRoleMapper, never()).delete(org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<UserRoleEntity>>any());
        verify(userRoleMapper, never()).insert(any(UserRoleEntity.class));
    }

    @Test
    void removingAssignmentAlsoRemovesRolesInThatOrganization() {
        UserMapper userMapper = mock(UserMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        UserAssignmentMapper userAssignmentMapper = mock(UserAssignmentMapper.class);
        OrgMapper orgMapper = mock(OrgMapper.class);
        UserEntity existing = new UserEntity();
        existing.setId(10L);
        existing.setUsername("assignment-user");
        existing.setVersion(0);
        when(userMapper.selectById(10L)).thenReturn(existing);
        when(userMapper.selectForUpdate(List.of(10L))).thenReturn(List.of(existing));
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.updateById(any(UserEntity.class))).thenReturn(1);
        UserAssignmentEntity removedAssignment = new UserAssignmentEntity();
        removedAssignment.setOrgId(20L);
        when(userAssignmentMapper.selectList(any())).thenReturn(List.of(removedAssignment));
        UserTxService service = new UserTxService(
                userMapper, userRoleMapper, userAssignmentMapper, new OrgReferenceService(orgMapper),
                mock(CurrentUserContext.class),
                new UserWriter(userMapper, userRoleMapper, userAssignmentMapper, new OrgReferenceService(orgMapper), mock(PasswordPolicyService.class)), mock(PasswordPolicyService.class), mock(AttachmentGateway.class));
        UserSaveForm form = new UserSaveForm();
        form.setId(10L);
        form.setVersion(0);
        form.setUsername("assignment-user");
        form.setName("任职用户");
        form.setNumber("U-ASG");
        form.setAssignments(List.of());

        service.save(form);

        verify(userRoleMapper).delete(any());
    }

    private static UserSaveForm newUserForm() {
        UserSaveForm form = new UserSaveForm();
        form.setUsername("assignment-user");
        form.setPassword("InitialPassword1!");
        form.setName("任职用户");
        form.setNumber("U-ASG");
        return form;
    }

    private static UserAssignmentForm assignment(Long orgId, boolean primary) {
        UserAssignmentForm assignment = new UserAssignmentForm();
        assignment.setOrgId(orgId);
        assignment.setPosition("工程师");
        assignment.setIsPrimary(primary);
        return assignment;
    }

    private static UserOrganizationRoleForm organizationRoles(Long orgId, Long... roleIds) {
        UserOrganizationRoleForm assignment = new UserOrganizationRoleForm();
        assignment.setOrgId(orgId);
        assignment.setExpectedRoleIds(List.of());
        assignment.setRoleIds(List.of(roleIds));
        return assignment;
    }
}
