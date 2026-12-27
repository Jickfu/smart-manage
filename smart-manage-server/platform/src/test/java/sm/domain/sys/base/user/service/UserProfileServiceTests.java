package sm.domain.sys.base.user.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.common.helper.UserCacheInvalidator;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.entity.OrgEntity;
import sm.domain.sys.base.org.service.OrgReferenceService;
import sm.domain.sys.base.user.converter.UserConverter;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.CurrentUserAvatarForm;
import sm.domain.sys.base.user.model.form.CurrentUserContactForm;
import sm.domain.sys.base.user.model.form.CurrentUserEmailBindForm;
import sm.domain.sys.base.user.model.form.CurrentUserEmailCodeRequestForm;
import sm.domain.sys.base.user.model.vo.UserInfoVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.context.CurrentUserContext;
import sm.system.security.crypto.BrowserPasswordCipher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserProfileServiceTests {

    @Test
    void operationsWithPositionalCredentialsOrContactValuesSuppressAuditBodies() throws Exception {
        for (var method : List.of(
                UserProfileService.class.getMethod("renameCurrentUser", String.class, String.class),
                UserProfileService.class.getMethod("updateCurrentContact", sm.domain.sys.base.user.model.form.CurrentUserContactForm.class),
                UserEmailPasswordService.class.getMethod("changeCurrentPassword", String.class, String.class),
                UserEmailPasswordService.class.getMethod("bindCurrentEmail", String.class, String.class))) {
            var audit = method.getAnnotation(sm.system.aop.log.BizLog.class);
            assertFalse(audit.recordRequest(), method.getName());
            assertFalse(audit.recordResponse(), method.getName());
        }
    }

    @Test
    void mailboxLengthIsCheckedBeforeIssuingOrConsumingTheBindingCode() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            String mailbox = "a".repeat(63) + "@" + "b".repeat(61) + "." + "c".repeat(61) + "." + "d".repeat(63) + ".com";
            assertEquals(255, mailbox.length());
            for (Class<?> form : List.of(CurrentUserEmailCodeRequestForm.class, CurrentUserEmailBindForm.class)) {
                assertTrue(validator.validateValue(form, "email", mailbox).isEmpty());
                assertFalse(validator.validateValue(form, "email", "a" + mailbox).isEmpty());
            }
        }
    }

    @Test
    void avatarCleanupUsesEachCommittedPreviousIdAndSkipsFailedUpdates() throws Exception {
        var context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        var updates = mock(UserTxService.class);
        var cache = mock(UserCacheInvalidator.class);
        var attachments = mock(AttachmentService.class);
        var service = new UserProfileService(mock(UserMapper.class), mock(UserAssignmentMapper.class),
                new OrgReferenceService(mock(OrgMapper.class)), attachments, updates, cache, mock(UserConverter.class),
                context, mock(BrowserPasswordCipher.class), mock(UserAuthenticationService.class),
                mock(SessionCredentialGuard.class));
        when(updates.updateCurrentAvatar(any(), any()))
                .thenReturn(10L, 11L).thenThrow(new BizException(ResultEnum.DATA_CONFLICT));
        service.updateCurrentAvatar(new CurrentUserAvatarForm(10L, 11L, "first"));
        service.updateCurrentAvatar(new CurrentUserAvatarForm(11L, 12L, "second"));
        assertThrows(BizException.class, () -> service.updateCurrentAvatar(new CurrentUserAvatarForm(11L, 13L, "stale")));
        verify(attachments, never()).listByIds(List.of(13L));
        verify(attachments, never()).deleteForAggregate(13L);
        verify(cache, times(2)).tryRefreshUsers(List.of(10L));
        verify(attachments).deleteForAggregate(10L);
        verify(attachments).deleteForAggregate(11L);
        verify(attachments, never()).deleteForAggregate(12L);
    }

    @Test
    void ownAvatarRemainsAvailableButOtherAvatarsRequireACurrentAssignment() {
        var context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOrgId()).thenReturn(20L);
        var mapper = mock(UserMapper.class);
        var current = new UserEntity();
        current.setAvatarAttachmentId(100L);
        var other = new UserEntity();
        other.setAvatarAttachmentId(110L);
        when(mapper.selectById(10L)).thenReturn(current);
        when(mapper.selectById(11L)).thenReturn(other);
        when(mapper.hasAvailableAssignment(10L, 20L)).thenReturn(true, false);
        var attachments = mock(AttachmentService.class);
        var avatar = new AttachmentEntity();
        when(attachments.requireAggregateAttachment(100L, UserResourceRegistration.RESOURCE_TYPE, "10")).thenReturn(avatar);
        when(attachments.requireAggregateAttachment(110L, UserResourceRegistration.RESOURCE_TYPE, "11")).thenReturn(avatar);
        var profile = new UserProfileService(mapper, null, null, attachments, null, null, null, context, null, null,
                new SessionCredentialGuard(new UserSessionStateVerifier(mapper), context));
        assertEquals(avatar, profile.requireAvatar(10L));
        verify(context, never()).getOrgId();
        assertEquals(avatar, profile.requireAvatar(11L));
        var failure = assertThrows(BizException.class, () -> profile.requireAvatar(11L));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), failure.getCode());
        verify(mapper, times(1)).selectById(11L);
    }

    @Test
    void contactCommandOnlyAcceptsValidPhoneNumbers() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var form = new CurrentUserContactForm();
            form.setVerificationMethod("PASSWORD");
            form.setPassword("encrypted");
            form.setType("PHONE");
            form.setValue("13800000000");
            assertTrue(validator.validate(form).isEmpty());
            form.setValue("123");
            assertEquals(1, validator.validate(form).size());
            form.setType("EMAIL");
            form.setValue("user@example.invalid");
            assertTrue(validator.validate(form).stream()
                    .anyMatch(error -> error.getPropertyPath().toString().equals("type")));
        }
    }

    @Test
    void missingCurrentUserTerminatesSessionAndReturnsUnauthorized() {
        UserMapper mapper = mock(UserMapper.class);
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        UserCacheInvalidator stateHelper = mock(UserCacheInvalidator.class);
        UserProfileService service = service(mapper, mock(UserAssignmentMapper.class),
                mock(OrgMapper.class), context, stateHelper);

        BizException exception = assertThrows(BizException.class, service::current);

        assertEquals(ResultEnum.UNAUTHORIZED.getCode(), exception.getCode());
        verify(stateHelper).tryRefreshUsers(List.of(10L));
    }

    @Test
    void disabledCurrentUserTerminatesSessionAndReturnsUnauthorized() {
        UserMapper mapper = mock(UserMapper.class);
        UserEntity user = new UserEntity();
        user.setEnabled(false);
        when(mapper.selectById(10L)).thenReturn(user);
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        UserCacheInvalidator stateHelper = mock(UserCacheInvalidator.class);
        UserProfileService service = service(mapper, mock(UserAssignmentMapper.class),
                mock(OrgMapper.class), context, stateHelper);

        assertThrows(BizException.class, service::current);

        verify(stateHelper).tryRefreshUsers(List.of(10L));
    }

    @Test
    void switchCurrentOrganizationOnlyAcceptsAvailableAssignment() {
        UserAssignmentMapper assignmentMapper = mock(UserAssignmentMapper.class);
        when(assignmentMapper.selectOne(any())).thenReturn(new UserAssignmentEntity());
        OrgMapper orgMapper = mock(OrgMapper.class);
        OrgEntity organization = new OrgEntity();
        organization.setId(20L);
        organization.setOrgType(OrgType.DEPARTMENT);
        organization.setEnabled(true);
        organization.setArchived(false);
        when(orgMapper.selectById(20L)).thenReturn(organization);
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        UserProfileService service = service(mock(UserMapper.class), assignmentMapper, orgMapper,
                context, mock(UserCacheInvalidator.class));

        service.switchCurrentOrganization(20L);

        verify(context).setOrgId(20L);
    }

    @Test
    void switchCurrentOrganizationRejectsUnknownAssignment() {
        UserAssignmentMapper assignmentMapper = mock(UserAssignmentMapper.class);
        when(assignmentMapper.selectOne(any())).thenReturn(null);
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        UserProfileService service = service(mock(UserMapper.class), assignmentMapper,
                mock(OrgMapper.class), context, mock(UserCacheInvalidator.class));

        assertThrows(BizException.class, () -> service.switchCurrentOrganization(20L));

        verify(context, never()).setOrgId(any());
    }

    @Test
    void unavailableSecondaryOrganizationStillAllowsPersonalSessionToChooseAnotherAssignment() {
        var userMapper = mock(UserMapper.class);
        var user = new UserEntity();
        user.setId(10L);
        user.setEnabled(true);
        when(userMapper.selectById(10L)).thenReturn(user);
        var assignments = mock(UserAssignmentMapper.class);
        var primary = new UserAssignmentEntity();
        primary.setOrgId(20L);
        primary.setIsPrimary(true);
        var secondary = new UserAssignmentEntity();
        secondary.setOrgId(21L);
        when(assignments.selectList(any())).thenReturn(List.of(primary, secondary));
        when(assignments.selectOne(any())).thenReturn(primary);
        var organizations = mock(OrgMapper.class);
        var available = organization(20L, null, "主职", OrgType.COMPANY);
        available.setNumberPath("MAIN");
        available.setNamePath("主职");
        var unavailable = organization(21L, null, "兼职", OrgType.COMPANY);
        unavailable.setEnabled(false);
        when(organizations.selectByIds(any())).thenReturn(List.of(available, unavailable));
        when(organizations.selectById(20L)).thenReturn(available);
        var context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOptionalOrgId()).thenReturn(21L);
        var converter = mock(UserConverter.class);
        when(converter.toInfoVO(user)).thenReturn(new UserInfoVO());
        var service = new UserProfileService(userMapper, assignments, new OrgReferenceService(organizations),
                mock(AttachmentService.class), mock(UserTxService.class), mock(UserCacheInvalidator.class),
                converter, context, mock(BrowserPasswordCipher.class), mock(UserAuthenticationService.class),
                mock(SessionCredentialGuard.class));
        var profile = service.current();
        assertNull(profile.getCurrentOrgId());
        assertEquals(List.of(20L), profile.getAssignments().stream().map(item -> item.getOrg().getId()).toList());
        var choices = service.currentOrganizations();
        assertEquals(1, choices.size());
        assertEquals(20L, choices.getFirst().id());
        assertEquals("MAIN", choices.getFirst().numberPath());
        assertEquals("主职", choices.getFirst().namePath());
        assertFalse(choices.getFirst().current());
        verify(context, never()).setOrgId(any());
        service.switchCurrentOrganization(20L);
        verify(context).setOrgId(20L);
    }

    @Test
    void currentUserContainsAbsoluteRootOrganizationName() {
        UserMapper userMapper = mock(UserMapper.class);
        UserEntity user = new UserEntity();
        user.setId(10L);
        user.setEnabled(true);
        when(userMapper.selectById(10L)).thenReturn(user);

        UserAssignmentMapper assignmentMapper = mock(UserAssignmentMapper.class);
        UserAssignmentEntity assignment = new UserAssignmentEntity();
        assignment.setId(100L);
        assignment.setOrgId(30L);
        assignment.setIsPrimary(true);
        when(assignmentMapper.selectList(any())).thenReturn(List.of(assignment));

        OrgEntity department = organization(30L, 20L, "研发部", OrgType.DEPARTMENT);
        OrgEntity company = organization(20L, 1L, "华东公司", OrgType.COMPANY);
        OrgEntity root = organization(1L, null, "集团总部", OrgType.GROUP);
        OrgMapper orgMapper = mock(OrgMapper.class);
        when(orgMapper.selectByIds(any())).thenReturn(List.of(department));
        when(orgMapper.selectById(20L)).thenReturn(company);
        when(orgMapper.selectById(1L)).thenReturn(root);

        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOptionalOrgId()).thenReturn(30L);
        UserConverter converter = mock(UserConverter.class);
        when(converter.toInfoVO(user)).thenReturn(new UserInfoVO());
        UserProfileService service = new UserProfileService(userMapper, assignmentMapper,
                new OrgReferenceService(orgMapper),
                mock(AttachmentService.class), mock(UserTxService.class), mock(UserCacheInvalidator.class),
                converter, context, mock(BrowserPasswordCipher.class),
                mock(UserAuthenticationService.class), mock(SessionCredentialGuard.class));

        UserInfoVO result = service.current();

        assertEquals("华东公司", result.getCompanyName());
        assertEquals("集团总部", result.getRootOrgName());
        assertTrue(service.currentOrganizations().getFirst().current());
        assertEquals(false, result.isAdministrator());
        // 身份取自安全上下文，而不是展示用户名；组织切换不重定义管理员。
        when(context.isAdministrator()).thenReturn(true);
        assertEquals(true, service.current().isAdministrator());
    }

    @Test
    void verifyCurrentPasswordDecryptsAndChecksCurrentUser() {
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        BrowserPasswordCipher cipher = mock(BrowserPasswordCipher.class);
        when(cipher.decrypt("encrypted-password")).thenReturn("plain-password");
        UserAuthenticationService authenticationService = mock(UserAuthenticationService.class);
        when(authenticationService.verifyCurrentPassword(10L, "plain-password")).thenReturn(true);
        UserProfileService service = service(context, cipher, authenticationService);

        service.verifyCurrentPassword("encrypted-password");

        verify(authenticationService).verifyCurrentPassword(10L, "plain-password");
    }

    @Test
    void verifyCurrentPasswordReportsOriginalPasswordError() {
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        BrowserPasswordCipher cipher = mock(BrowserPasswordCipher.class);
        when(cipher.decrypt("encrypted-password")).thenReturn("wrong-password");
        UserProfileService service = service(context, cipher, mock(UserAuthenticationService.class));

        BizException exception = assertThrows(BizException.class,
                () -> service.verifyCurrentPassword("encrypted-password"));

        assertEquals("参数异常：原密码不正确", exception.getMsg());
    }

    private OrgEntity organization(Long id, Long parentId, String name, OrgType orgType) {
        OrgEntity organization = new OrgEntity();
        organization.setId(id);
        organization.setParentId(parentId);
        organization.setName(name);
        organization.setOrgType(orgType);
        organization.setEnabled(true);
        organization.setArchived(false);
        return organization;
    }

    private UserProfileService service(UserMapper mapper, UserAssignmentMapper assignmentMapper,
            OrgMapper orgMapper, CurrentUserContext context, UserCacheInvalidator stateHelper) {
        return new UserProfileService(mapper, assignmentMapper, new OrgReferenceService(orgMapper),
                mock(AttachmentService.class),
                mock(UserTxService.class), stateHelper,
                mock(UserConverter.class), context, mock(BrowserPasswordCipher.class),
                mock(UserAuthenticationService.class), mock(SessionCredentialGuard.class));
    }

    private UserProfileService service(CurrentUserContext context, BrowserPasswordCipher cipher,
            UserAuthenticationService authenticationService) {
        return new UserProfileService(mock(UserMapper.class), mock(UserAssignmentMapper.class),
                new OrgReferenceService(mock(OrgMapper.class)), mock(AttachmentService.class),
                mock(UserTxService.class), mock(UserCacheInvalidator.class),
                mock(UserConverter.class), context, cipher, authenticationService, mock(SessionCredentialGuard.class));
    }
}
