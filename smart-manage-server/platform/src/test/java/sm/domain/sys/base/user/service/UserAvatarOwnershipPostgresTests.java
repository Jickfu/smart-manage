package sm.domain.sys.base.user.service;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.attachment.service.AttachmentTestSupport;
import sm.domain.sys.base.common.helper.UserCacheInvalidator;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.mapper.UserRoleMapper;
import sm.domain.sys.base.user.model.form.CurrentUserAvatarForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.storage.FileStorageService;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class UserAvatarOwnershipPostgresTests {
    private static final long USER = -946300001L;
    private static final long ORIGINAL = -946300002L;
    private static final long REPLACEMENT = -946300003L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(UserMapper.class, UserAssignmentMapper.class,
            UserRoleMapper.class, AttachmentMapper.class, BizAttachmentMapper.class);
    private final FileStorageService storage = mock(FileStorageService.class);
    private AttachmentService attachments;
    private UserMapper users;
    private UserService administration;
    private UserProfileService profile;

    @BeforeEach
    void setUp() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml",
                "mapper/sys/base/attachment/AttachmentMapper.xml");
        users = session.getMapper(UserMapper.class);
        attachments = AttachmentTestSupport.service(session, database.transaction.getTransactionManager(),
                new UserResourceRegistration(users), USER, storage);
        var administrator = mock(CurrentUserContext.class);
        when(administrator.getUserId()).thenReturn(1L);
        var owner = mock(CurrentUserContext.class);
        when(owner.getUserId()).thenReturn(USER);
        var assignments = session.getMapper(UserAssignmentMapper.class);
        var commands = new UserTxService(users, session.getMapper(UserRoleMapper.class), assignments, null,
                administrator, null, null, attachments);
        var cache = mock(UserCacheInvalidator.class);
        administration = new UserService(users, assignments, null, attachments, commands, cache, null, administrator);
        profile = new UserProfileService(users, assignments, null, attachments, commands, cache, null, owner, null, null, null);
        database.jdbc.update("""
                INSERT INTO t_sys_attachment(id, original_name, storage_type, object_key, status, create_user, upload_session_id, expires_at)
                VALUES (?, 'old.png', 'LOCAL', 'avatar-old', 'ACTIVE', ?, NULL, NULL),
                       (?, 'new.png', 'LOCAL', 'avatar-new', 'TEMP', ?, 'session', now() + interval '1 hour')
                """, ORIGINAL, USER, REPLACEMENT, USER);
        database.jdbc.update("""
                INSERT INTO t_sys_biz_attachment(id, attachment_id, biz_type, biz_id)
                VALUES (?, ?, 'sys.base.user-avatar', ?), (?, ?, 'sys.base.user-avatar', NULL)
                """, ORIGINAL, ORIGINAL, String.valueOf(USER), REPLACEMENT, REPLACEMENT);
        database.jdbc.update("""
                INSERT INTO t_sys_user(id, username, name, number, password, enabled, avatar_attachment_id)
                VALUES (?, 'verify-avatar', '头像用户', 'verify-avatar', '', true, ?)
                """, USER, ORIGINAL);
    }

    @AfterEach
    void cleanUp() {
        database.jdbc.update("DELETE FROM t_sys_user WHERE id=?", USER);
        database.jdbc.update("DELETE FROM t_sys_biz_attachment WHERE attachment_id IN (?, ?)", ORIGINAL, REPLACEMENT);
        database.jdbc.update("DELETE FROM t_sys_attachment WHERE id IN (?, ?)", ORIGINAL, REPLACEMENT);
    }

    @Test
    void genericDeleteCannotDetachActiveAvatarButOwnerCanDiscardTemporaryUpload() throws Exception {
        try (var login = mockStatic(StpUtil.class)) {
            var failure = assertThrows(BizException.class, () -> attachments.delete(ORIGINAL, null));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), failure.getCode());
            attachments.delete(REPLACEMENT, "session");
        }
        assertOriginalBound();
        assertDeleted(REPLACEMENT);
        verify(storage).delete("avatar-new");
    }

    @Test
    void userDeletionRollsBackAttachmentAndDoesNotTouchStorage() {
        database.transaction.executeWithoutResult(status -> {
            administration.deleteById(USER);
            assertNull(users.selectById(USER));
            assertEquals("PENDING_DELETE", attachmentStatus(ORIGINAL));
            status.setRollbackOnly();
        });
        assertOriginalBound();
        verifyNoInteractions(storage);
    }

    @Test
    void deletionWaitingForAvatarChangeRemovesNewlyCommittedAvatar() throws Exception {
        database.verifyContention(() -> profile.updateCurrentAvatar(new CurrentUserAvatarForm(ORIGINAL, REPLACEMENT, "session")),
                () -> administration.deleteById(USER));
        assertNull(users.selectById(USER));
        assertDeleted(ORIGINAL);
        assertDeleted(REPLACEMENT);
        verify(storage).delete("avatar-old");
        verify(storage).delete("avatar-new");
    }

    private void assertOriginalBound() {
        assertEquals(ORIGINAL, users.selectById(USER).getAvatarAttachmentId());
        assertEquals("ACTIVE", attachmentStatus(ORIGINAL));
        assertEquals(String.valueOf(USER), database.jdbc.queryForObject(
                "SELECT biz_id FROM t_sys_biz_attachment WHERE attachment_id=?", String.class, ORIGINAL));
    }

    private void assertDeleted(Long attachmentId) {
        assertEquals("DELETED", attachmentStatus(attachmentId));
        assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_biz_attachment WHERE attachment_id=?", Integer.class, attachmentId));
    }

    private String attachmentStatus(Long attachmentId) {
        return database.jdbc.queryForObject("SELECT status FROM t_sys_attachment WHERE id=?", String.class, attachmentId);
    }
}
