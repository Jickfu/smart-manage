package sm.domain.sys.base.user.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.base.common.helper.UserCacheInvalidator;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.service.OrgReferenceService;
import sm.domain.sys.base.org.service.OrgService;
import sm.domain.sys.base.org.service.OrgTestSupport;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.role.mapper.RoleMapper;
import sm.domain.sys.base.sysparam.model.RegistrationPolicy;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.domain.sys.base.user.constant.UserPermission;
import sm.domain.sys.base.user.converter.UserConverter;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.mapper.UserRoleMapper;
import sm.domain.sys.base.user.model.UserCredentialSnapshot;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.CurrentUserAvatarForm;
import sm.domain.sys.base.user.model.form.CurrentUserProfileForm;
import sm.domain.sys.base.user.model.form.UserAssignmentForm;
import sm.domain.sys.base.user.model.form.UserOrganizationRoleForm;
import sm.domain.sys.base.user.model.form.UserRoleAssignmentSaveForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.weakpassword.service.PasswordPolicyService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 使用真实授权查询、用户 Mapper 和 Spring 事务验证委派权限不能接管保留账号。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class UserLifecycleSecurityPostgresTests {
    private static final long DELEGATE_ID = 9200000201L;
    private static final long ROLE_ID = 9200000202L;
    private JdbcTemplate jdbc;
    private UserMapper mapper;
    private OrgMapper orgMapper;
    private OrgService orgCommands;
    private UserService service;
    private UserTxService transaction;
    private UserWriter writer;
    private PostgresWriteFixture database;
    private Long orgId;

    private SysParamService registrationParameters;
    private UserRegistrationTxService registration;
    private UserAuthenticationService authentication;

    @BeforeEach
    void setUp() throws Exception {
        database = new PostgresWriteFixture(UserMapper.class, UserRoleMapper.class, UserAssignmentMapper.class, OrgMapper.class, PermissionMapper.class);
        jdbc = database.jdbc;
        var session = database.session("mapper/common/ListSqlQueryMapper.xml",
                "mapper/sys/base/user/UserMapper.xml",
                "mapper/sys/base/user/UserRoleMapper.xml",
                "mapper/sys/base/permission/PermissionMapper.xml");
        mapper = session.getMapper(UserMapper.class);
        var roles = session.getMapper(UserRoleMapper.class);
        var assignments = session.getMapper(UserAssignmentMapper.class);
        orgMapper = session.getMapper(OrgMapper.class);
        orgCommands = OrgTestSupport.commands(orgMapper, new UserAssignmentReferenceService(assignments));
        var organizations = new OrgReferenceService(orgMapper);
        var identity = mock(CurrentUserContext.class);
        when(identity.getUserId()).thenReturn(DELEGATE_ID);
        orgId = jdbc.queryForObject("SELECT org_id FROM t_sys_user_assignment WHERE user_id=1 AND is_primary=true", Long.class);
        when(identity.getOrgId()).thenReturn(orgId);
        when(identity.getOptionalOrgId()).thenReturn(orgId);
        when(identity.isAdministrator()).thenReturn(false);
        var policy = mock(PasswordPolicyService.class);
        writer = new UserWriter(mapper, roles, assignments, organizations, policy);
        var target = new UserTxService(mapper, roles, assignments, organizations, identity, writer,
                policy, mock(AttachmentGateway.class));
        registrationParameters = mock(SysParamService.class);
        registration = new UserRegistrationTxService(registrationParameters, writer);
        authentication = new UserAuthenticationService(mapper, assignments, organizations, target,
                mock(UserCacheInvalidator.class), mock(RegularUserCredentialService.class),
                mock(AdministratorUserCredentialService.class));
        var proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(database.transaction.getTransactionManager(), new AnnotationTransactionAttributeSource()));
        transaction = (UserTxService) proxy.getProxy();
        service = new UserService(mapper, new UserAssignmentLoader(assignments, organizations), organizations, mock(AttachmentService.class),
                transaction, mock(UserCacheInvalidator.class), mock(UserConverter.class));
        jdbc.update("INSERT INTO t_sys_user(id, username, name, number, password, enabled) VALUES (?, 'lifecycle-delegate', '委派管理员', 'lifecycle-delegate', '', true)", DELEGATE_ID);
        jdbc.update("""
                INSERT INTO t_sys_user_assignment(id, user_id, org_id, position, is_primary, is_org_leader)
                VALUES (?, ?, ?, '测试任职', true, false)
                """, DELEGATE_ID, DELEGATE_ID, orgId);
        jdbc.update("INSERT INTO t_sys_role(id, name, number) VALUES (?, '用户生命周期测试', 'lifecycle-delegate-role')", ROLE_ID);
        jdbc.update("INSERT INTO t_sys_user_role(id, user_id, org_id, role_id) VALUES (?, ?, ?, ?)", ROLE_ID, DELEGATE_ID, orgId, ROLE_ID);
        jdbc.update("""
                INSERT INTO t_sys_role_perms(id, role_id, permission_id)
                SELECT ? + row_number() OVER (ORDER BY id), ?, id FROM t_sys_permission
                WHERE number IN (?, ?, ?, ?)
                """, ROLE_ID, ROLE_ID, UserPermission.SAVE, UserPermission.DELETE, UserPermission.ENABLE, UserPermission.DISABLE);
        var loader = new StpInterfaceImpl(identity, new UserAuthorizationAccessor(
                session.getMapper(PermissionMapper.class), mock(RoleMapper.class)));
        var permissions = loader.getPermissionList(DELEGATE_ID, "login");
        assertTrue(permissions.containsAll(List.of(UserPermission.SAVE, UserPermission.DELETE,
                UserPermission.ENABLE, UserPermission.DISABLE)));
        assertFalse(permissions.contains("*"));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM t_sys_role_perms WHERE role_id=?", ROLE_ID);
        jdbc.update("DELETE FROM t_sys_user_role WHERE user_id=?", DELEGATE_ID);
        jdbc.update("DELETE FROM t_sys_role WHERE id IN (?, ?)", ROLE_ID, ROLE_ID + 1);
        jdbc.update("DELETE FROM t_sys_user_assignment WHERE user_id=?", DELEGATE_ID);
        jdbc.update("DELETE FROM t_sys_user WHERE id=?", DELEGATE_ID);
        jdbc.update("DELETE FROM t_sys_org_number_history WHERE org_id IN (?,?)", DELEGATE_ID, DELEGATE_ID + 1);
        jdbc.update("DELETE FROM t_sys_org WHERE id IN (?,?)", DELEGATE_ID, DELEGATE_ID + 1);
    }

    @Test
    void userReferenceReadsOnlyContractFieldsAndRetainsLoginAndEmail() {
        jdbc.update("UPDATE t_sys_user SET email=? WHERE id=?", "delegate@example.invalid", DELEGATE_ID);

        var reference = new UserReferenceService(mapper).require(DELEGATE_ID);

        assertEquals(new sm.domain.sys.base.user.contract.UserReference(DELEGATE_ID,
                "lifecycle-delegate", "委派管理员", "lifecycle-delegate", "delegate@example.invalid", true), reference);
    }

    @Test
    void importConflictsMatchUniqueIndexesAndAllowAbsentContactColumns() {
        jdbc.update("UPDATE t_sys_user SET email=?, phone=? WHERE id=?", " Scoped@EXAMPLE.invalid ", " 13800000002 ", DELEGATE_ID);
        assertEquals(DELEGATE_ID, mapper.selectImportConflicts(Set.of("lifecycle-delegate"), Set.of(), Set.of()).getFirst().getId());
        assertEquals(DELEGATE_ID, mapper.selectImportConflicts(Set.of("another-user"), Set.of("scoped@example.invalid"), Set.of()).getFirst().getId());
        assertEquals(DELEGATE_ID, mapper.selectImportConflicts(Set.of("another-user"), Set.of(), Set.of("13800000002")).getFirst().getId());
    }

    @Test
    void delegatedCrudCannotChangeAdministratorOrAnyMemberOfMixedBatch() {
        var before = administratorSnapshot();
        assertDenied(() -> service.save(form(null, "administrator")));
        assertDenied(() -> service.save(form(1L, "administrator")));
        // 空任职和伪造用户名也必须按数据库目标拒绝，不能停用或移除管理员主职。
        assertDenied(() -> service.save(form(1L, "forged-name")));
        assertDenied(() -> service.disable(List.of(DELEGATE_ID, 1L)));
        assertDenied(() -> service.enable(List.of(DELEGATE_ID, 1L)));
        assertDenied(() -> service.deleteById(1L));
        assertEquals(before, administratorSnapshot());
        assertTrue(mapper.selectById(DELEGATE_ID).getEnabled());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_user WHERE username='administrator'", Integer.class));
    }

    @Test
    void transactionAndImportWriterCannotBypassPublicServiceGuard() {
        var before = administratorSnapshot();
        assertDenied(() -> transaction.save(form(null, "administrator")));
        assertDenied(() -> transaction.save(form(1L, "forged-name"), 1L));
        assertDenied(() -> transaction.deleteById(1L));
        assertDenied(() -> transaction.updateEnabled(List.of(DELEGATE_ID, 1L), false));
        assertDenied(() -> transaction.updateEnabled(List.of(DELEGATE_ID, 1L), true));
        assertDenied(() -> database.transaction.executeWithoutResult(status -> writer.save(form(1L, "forged-name"), 1L)));
        assertEquals(before, administratorSnapshot());
    }

    @Test
    void reservedNameCannotBeRecreatedEvenWhenAdministratorRowIsAbsent() {
        // 仅在回滚事务内模拟账号缺失，确保保留名保护不依赖重复用户名检查。
        var before = administratorSnapshot();
        database.transaction.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM t_sys_user_role WHERE user_id=1");
            jdbc.update("DELETE FROM t_sys_user_assignment WHERE user_id=1");
            jdbc.update("DELETE FROM t_sys_user WHERE id=1");
            assertDenied(() -> service.save(form(null, "administrator")));
            status.setRollbackOnly();
        });
        assertEquals(before, administratorSnapshot());
    }

    @Test
    void ordinaryUserEditingAndDeletionRemainAvailable() {
        var existing = mapper.selectById(DELEGATE_ID);
        var form = form(DELEGATE_ID, existing.getUsername());
        form.setNumber(existing.getNumber());
        form.setVersion(existing.getVersion());
        service.save(form);
        assertTrue(mapper.selectById(DELEGATE_ID).getEnabled());
        assertEquals(existing.getCredentialGeneration() + 1,
                mapper.selectById(DELEGATE_ID).getCredentialGeneration());
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM t_sys_user_assignment WHERE user_id=?", Integer.class, DELEGATE_ID));
        // 保留既有禁止删除当前用户规则，测试另一操作者的正常删除。
        database.transaction.executeWithoutResult(status -> {
            writer.save(form(null, "ordinary-lifecycle-test"), ROLE_ID);
            service.deleteById(ROLE_ID);
            assertNull(mapper.selectById(ROLE_ID));
            status.setRollbackOnly();
        });
    }

    @Test
    void changingEmailResetsVerificationButOmittingContactAndImportingWithoutAvatarPreserveThem() {
        database.transaction.executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO t_sys_attachment(id, original_name, storage_type, object_key, status)
                    VALUES (?, 'avatar.png', 'LOCAL', 'avatar-test', 'ACTIVE')
                    """, DELEGATE_ID);
            jdbc.update("""
                    UPDATE t_sys_user SET email = 'old@example.invalid', email_verified_at = now(),
                        avatar_attachment_id = ?, phone = '13800000000' WHERE id = ?
                    """, DELEGATE_ID, DELEGATE_ID);
            var original = mapper.selectById(DELEGATE_ID);
            var imported = form(DELEGATE_ID, original.getUsername());
            writer.saveBatch(List.of(imported), Map.of());
            var preserved = mapper.selectById(DELEGATE_ID);
            assertEquals(original.getEmail(), preserved.getEmail());
            assertEquals(original.getEmailVerifiedAt(), preserved.getEmailVerifiedAt());
            assertEquals(DELEGATE_ID, preserved.getAvatarAttachmentId());
            assertEquals("13800000000", preserved.getPhone());

            imported.setVersion(preserved.getVersion());
            imported.setEmail("replacement@example.invalid");
            writer.saveBatch(List.of(imported), Map.of());
            var changed = mapper.selectById(DELEGATE_ID);
            assertEquals("replacement@example.invalid", changed.getEmail());
            assertNull(changed.getEmailVerifiedAt());
            assertEquals(preserved.getCredentialGeneration() + 1, changed.getCredentialGeneration());
            assertEquals(DELEGATE_ID, transaction.updateCurrentAvatar(DELEGATE_ID,
                    new CurrentUserAvatarForm(DELEGATE_ID, null, null)));
            assertNull(mapper.selectById(DELEGATE_ID).getAvatarAttachmentId());
            var edit = form(DELEGATE_ID, changed.getUsername());
            edit.setEmail("");
            edit.setPhone("");
            transaction.save(edit);
            var cleared = mapper.selectById(DELEGATE_ID);
            assertNull(cleared.getEmail());
            assertNull(cleared.getPhone());
            transaction.bindVerifiedEmail(new UserCredentialSnapshot(DELEGATE_ID, null, cleared.getCredentialGeneration()),
                    "verified@example.invalid");
            assertNotNull(mapper.selectById(DELEGATE_ID).getEmailVerifiedAt());
            status.setRollbackOnly();
        });
    }

    @Test
    void staleProfileCannotRestoreDeletedAvatarOrRemoveItsReplacement() {
        var identity = mock(CurrentUserContext.class);
        when(identity.getUserId()).thenReturn(DELEGATE_ID);
        var attachments = mock(AttachmentService.class);
        var profile = new UserProfileService(mapper, null, null, attachments, transaction,
                mock(UserCacheInvalidator.class), null, identity, null, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO t_sys_attachment(id, original_name, storage_type, object_key, status)
                    VALUES (?, 'old.png','LOCAL','avatar-old','DELETED'), (?, 'current.png','LOCAL','avatar-current','ACTIVE')
                    """, DELEGATE_ID, DELEGATE_ID + 1);
            jdbc.update("UPDATE t_sys_user SET avatar_attachment_id=? WHERE id=?", DELEGATE_ID + 1, DELEGATE_ID);
            var edit = new CurrentUserProfileForm();
            edit.setName("仅改姓名");
            profile.updateCurrentProfile(edit);
            assertEquals("仅改姓名", mapper.selectById(DELEGATE_ID).getName());
            assertThrows(BizException.class,
                    () -> profile.updateCurrentAvatar(new CurrentUserAvatarForm(DELEGATE_ID, null, null)));
            assertThrows(BizException.class,
                    () -> profile.updateCurrentAvatar(new CurrentUserAvatarForm(DELEGATE_ID, DELEGATE_ID + 2, "stale")));
            assertThrows(BizException.class,
                    () -> profile.updateCurrentAvatar(new CurrentUserAvatarForm(DELEGATE_ID + 1, DELEGATE_ID, null)));
            assertEquals(DELEGATE_ID + 1, mapper.selectById(DELEGATE_ID).getAvatarAttachmentId());
            verifyNoInteractions(attachments);
        });
    }

    @Test
    void organizationTypeMustRespectChildrenAndMovingToRootAndUnarchivingClearNullableColumns() {
        database.transaction.executeWithoutResult(status -> {
            var company = organization("verify-company", null, OrgType.COMPANY);
            Long companyId = orgCommands.save(company);
            company.setId(companyId);
            company.setVersion(0);
            var branch = organization("verify-branch", companyId, OrgType.COMPANY);
            Long branchId = orgCommands.save(branch);
            Long departmentId = orgCommands.save(organization("verify-department", branchId, OrgType.DEPARTMENT));
            company.setOrgType(OrgType.DEPARTMENT);
            assertThrows(BizException.class, () -> orgCommands.save(company));
            branch.setId(branchId);
            branch.setVersion(0);
            branch.setParentId(null);
            orgCommands.save(branch);
            assertNull(orgMapper.selectById(branchId).getParentId());
            assertEquals("verify-branch/verify-department", orgMapper.selectById(departmentId).getNumberPath());
            orgCommands.save(company);
            assertEquals(OrgType.DEPARTMENT, orgMapper.selectById(companyId).getOrgType());
            orgCommands.archive(OrgTestSupport.status(orgMapper, companyId));
            assertNotNull(orgMapper.selectById(companyId).getArchivedAt());
            orgCommands.unarchive(OrgTestSupport.status(orgMapper, companyId));
            var unarchived = orgMapper.selectById(companyId);
            assertFalse(unarchived.getArchived());
            assertFalse(unarchived.getEnabled());
            assertNull(unarchived.getArchivedAt());
            orgCommands.enable(OrgTestSupport.status(orgMapper, companyId));
            assertTrue(orgMapper.selectById(companyId).getEnabled());
            status.setRollbackOnly();
        });
    }

    private OrgSaveForm organization(String number, Long parent, OrgType type) {
        var result = new OrgSaveForm();
        result.setNumber(number);
        result.setName(number);
        result.setParentId(parent);
        result.setOrgType(type);
        return result;
    }

    @Test
    void parentArchiveAndChildUnarchiveCannotBothCommitInEitherOrder() throws Exception {
        long parent = DELEGATE_ID;
        long child = DELEGATE_ID + 1;
        jdbc.update("""
                INSERT INTO t_sys_org(id,name,number,number_path,name_path,org_type,parent_id,enabled,archived,archived_at)
                VALUES (?, '父', 'verify-parent', 'verify-parent', '父', 'COMPANY', NULL, true, false, NULL),
                       (?, '子', 'verify-child', 'verify-parent/verify-child', '父/子', 'DEPARTMENT', ?, false, true, now())
                """, parent, child, parent);
        Runnable archiveParent = () -> orgCommands.archive(OrgTestSupport.status(orgMapper, parent));
        Runnable unarchiveChild = () -> orgCommands.unarchive(OrgTestSupport.status(orgMapper, child));
        var first = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> database.verifyContention(archiveParent, unarchiveChild));
        assertTrue(first.getCause() instanceof BizException);
        assertTrue(orgMapper.selectById(parent).getArchived());
        assertTrue(orgMapper.selectById(child).getArchived());
        database.transaction.executeWithoutResult(status -> orgCommands.unarchive(OrgTestSupport.status(orgMapper, parent)));
        var second = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> database.verifyContention(unarchiveChild, archiveParent));
        assertTrue(second.getCause() instanceof BizException);
        assertFalse(orgMapper.selectById(parent).getArchived());
        assertFalse(orgMapper.selectById(child).getArchived());
        database.transaction.executeWithoutResult(status -> orgCommands.archive(OrgTestSupport.status(orgMapper, parent, child)));
        database.transaction.executeWithoutResult(status -> orgCommands.unarchive(OrgTestSupport.status(orgMapper, child, parent)));
        assertFalse(orgMapper.selectById(parent).getArchived());
        assertFalse(orgMapper.selectById(child).getArchived());
        assertFalse(orgMapper.selectById(child).getEnabled());
    }

    @Test
    void disablingOrArchivingOrganizationAndEnablingItsPrimaryUserAreMutuallyExclusive() throws Exception {
        jdbc.update("""
                INSERT INTO t_sys_org(id,name,number,number_path,name_path,org_type)
                VALUES (?, '启停测试', 'verify-primary', 'verify-primary', '启停测试', 'COMPANY')
                """, DELEGATE_ID);
        jdbc.update("UPDATE t_sys_user SET enabled=false WHERE id=?", DELEGATE_ID);
        jdbc.update("UPDATE t_sys_user_assignment SET org_id=? WHERE user_id=?", DELEGATE_ID, DELEGATE_ID);
        List<Long> targets = List.of(DELEGATE_ID);
        var disabled = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> database.verifyContention(() -> orgCommands.disable(OrgTestSupport.status(orgMapper, DELEGATE_ID)), () -> transaction.updateEnabled(targets, true)));
        assertTrue(disabled.getCause() instanceof BizException);
        assertFalse(mapper.selectById(DELEGATE_ID).getEnabled());
        database.transaction.executeWithoutResult(status -> orgCommands.enable(OrgTestSupport.status(orgMapper, DELEGATE_ID)));
        var archive = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> database.verifyContention(() -> transaction.updateEnabled(targets, true), () -> orgCommands.archive(OrgTestSupport.status(orgMapper, DELEGATE_ID))));
        assertTrue(archive.getCause() instanceof BizException);
        assertTrue(mapper.selectById(DELEGATE_ID).getEnabled());
        assertTrue(orgMapper.selectById(DELEGATE_ID).getEnabled());
    }

    @Test
    void userRowSerializesRoleReplacementsAndAssignmentRemoval() throws Exception {
        jdbc.update("INSERT INTO t_sys_role(id, name, number) VALUES (?, '另一角色', 'lifecycle-other-role')", ROLE_ID + 1);
        assertTrue(mapper.hasAvailableAssignment(DELEGATE_ID, orgId));
        var original = List.of(ROLE_ID);
        List<Long> empty = List.of();
        // 两个编辑者从相同授权出发，旧页面即使等待了撤权事务，也不能恢复已经撤销的角色。
        var stale = roleForm(original, List.of(ROLE_ID, ROLE_ID + 1));
        var conflict = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> database.verifyContention(() -> transaction.saveRoleAssignment(roleForm(original, empty)),
                        () -> transaction.saveRoleAssignment(stale)));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertInstanceOf(BizException.class, conflict.getCause()).getCode());
        assertEquals(empty, assignedRoles());
        var grantConflict = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> database.verifyContention(() -> transaction.saveRoleAssignment(roleForm(empty, original)),
                        () -> transaction.saveRoleAssignment(roleForm(empty, List.of(ROLE_ID + 1)))));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertInstanceOf(BizException.class, grantConflict.getCause()).getCode());
        assertEquals(original, assignedRoles());

        var removeAssignment = form(DELEGATE_ID, "lifecycle-delegate");
        database.verifyContention(() -> transaction.saveRoleAssignment(roleForm(original, List.of(ROLE_ID + 1))),
                () -> transaction.save(removeAssignment));
        assertEquals(empty, assignedRoles());
        assertFalse(mapper.hasAvailableAssignment(DELEGATE_ID, orgId));
        var removed = assertThrows(BizException.class, () -> transaction.saveRoleAssignment(roleForm(empty, original)));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), removed.getCode());
    }

    @Test
    void unchangedArchivedAssignmentAllowsProfileEditsButDoesNotAllowReassignment() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("INSERT INTO t_sys_org(id,name,number,number_path,name_path) VALUES (?, '历史组织', 'former', 'former', '历史组织')", DELEGATE_ID);
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary) VALUES (?,?,?,'兼职',false)", DELEGATE_ID + 1, DELEGATE_ID, DELEGATE_ID);
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (?,?,?,?)", ROLE_ID + 2, DELEGATE_ID, DELEGATE_ID, ROLE_ID);
            orgCommands.archive(OrgTestSupport.status(orgMapper, DELEGATE_ID));
            var main = new sm.domain.sys.base.user.model.form.UserAssignmentForm();
            main.setOrgId(orgId);
            main.setPosition("测试任职");
            main.setIsPrimary(true);
            var former = new sm.domain.sys.base.user.model.form.UserAssignmentForm();
            former.setOrgId(DELEGATE_ID);
            former.setPosition("兼职");
            var edit = form(DELEGATE_ID, "lifecycle-delegate");
            edit.setAssignments(List.of(main, former));
            writer.save(edit, null);
            assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM t_sys_user_role WHERE user_id=?", Integer.class, DELEGATE_ID));
            edit.setVersion(mapper.selectById(DELEGATE_ID).getVersion());
            former.setIsOrgLeader(true);
            assertThrows(BizException.class, () -> writer.save(edit, null));
        });
    }

    @Test
    void savingOnePositionLocksRetainedAssignmentsBeforeTheChangedOrganization() throws Exception {
        long retained = DELEGATE_ID;
        long changed = DELEGATE_ID + 1;
        jdbc.update("""
                INSERT INTO t_sys_org(id,name,number,number_path,name_path) VALUES
                    (?, '保留兼职', 'kept', 'kept', '保留兼职'), (?, '调整兼职', 'edited', 'edited', '调整兼职')
                """, retained, changed);
        jdbc.update("""
                INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary)
                VALUES (?,?,?,'原职',false),(?,?,?,'原职',false)
                """, retained + 2, DELEGATE_ID, retained, changed + 2, DELEGATE_ID, changed);
        var edit = form(DELEGATE_ID, "lifecycle-delegate");
        edit.setAssignments(List.of(position(orgId, "测试任职", true),
                position(changed, "新职", false), position(retained, "原职", false)));
        // 第二个事务在较大 ID 等待时，应已按顺序锁住较小 ID，后续重插任职才不会反向等待。
        database.verifyContention(() -> orgMapper.selectForUpdate(List.of(changed)),
                () -> writer.save(edit, null),
                () -> assertTrue(jdbc.queryForList("SELECT id FROM t_sys_org WHERE id=? FOR UPDATE SKIP LOCKED",
                        Long.class, retained).isEmpty()));
        assertEquals("新职", jdbc.queryForObject(
                "SELECT position FROM t_sys_user_assignment WHERE user_id=? AND org_id=?", String.class, DELEGATE_ID, changed));
    }

    @Test
    void importRejectsOrganizationRenumberedAfterPreflight() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var original = new OrgReferenceService(orgMapper).require(orgId);
            var imported = form(DELEGATE_ID, "lifecycle-delegate");
            imported.setAssignments(List.of(position(orgId, "新职位", true)));
            jdbc.update("UPDATE t_sys_org SET number='renumbered-during-import' WHERE id=?", orgId);
            assertThrows(UserWriter.OrganizationChanged.class, () -> writer.saveBatch(List.of(imported),
                    Map.of(original.number(), original)));
            assertEquals("测试任职", jdbc.queryForObject(
                    "SELECT position FROM t_sys_user_assignment WHERE user_id=? AND org_id=?", String.class, DELEGATE_ID, orgId));
        });
    }

    private UserAssignmentForm position(long organizationId, String title, boolean primary) {
        var assignment = new UserAssignmentForm();
        assignment.setOrgId(organizationId);
        assignment.setPosition(title);
        assignment.setIsPrimary(primary);
        return assignment;
    }

    private List<Long> assignedRoles() {
        return jdbc.queryForList("SELECT role_id FROM t_sys_user_role WHERE user_id=?", Long.class, DELEGATE_ID);
    }

    private UserRoleAssignmentSaveForm roleForm(List<Long> expected, List<Long> roleIds) {
        var assignment = new UserOrganizationRoleForm();
        assignment.setOrgId(orgId);
        assignment.setExpectedRoleIds(expected);
        assignment.setRoleIds(roleIds);
        var form = new UserRoleAssignmentSaveForm();
        form.setUserId(DELEGATE_ID);
        form.setAssignments(List.of(assignment));
        return form;
    }

    @Test
    void verifiedRegistrationCreatesPersonalOrOrganizationSessionAccordingToPolicy() {
        database.transaction.executeWithoutResult(status -> {
            when(registrationParameters.getRegistrationPolicy())
                    .thenReturn(RegistrationPolicy.parse("UNASSIGNED"));
            Long personalId = registration.register("registered-personal", "personal@example.invalid", "test-password");
            UserEntity personal = mapper.selectById(personalId);
            assertTrue(personal.getEnabled());
            assertFalse(personal.getPasswordReset());
            assertNotNull(personal.getEmailVerifiedAt());
            var emailLogin = authentication.authenticate("PERSONAL@example.invalid", "test-password");
            assertEquals(personalId, emailLogin.userId());
            assertNull(emailLogin.orgId());
            assertEquals(authentication.protectionIdentity("registered-personal"),
                    authentication.protectionIdentity("PERSONAL@example.invalid"));

            when(registrationParameters.getRegistrationPolicy()).thenReturn(
                    RegistrationPolicy.parse("ORGANIZATION:" + orgId + ":注册成员"));
            Long assignedId = registration.register("registered-assigned", "assigned@example.invalid", "test-password");
            var assignedLogin = authentication.authenticate("registered-assigned", "test-password");
            assertEquals(assignedId, assignedLogin.userId());
            assertEquals(orgId, assignedLogin.orgId());
            status.setRollbackOnly();
        });
    }

    private Object administratorSnapshot() {
        return List.of(jdbc.queryForMap("SELECT * FROM t_sys_user WHERE id=1"),
                jdbc.queryForList("SELECT * FROM t_sys_user_assignment WHERE user_id=1 ORDER BY id"),
                jdbc.queryForList("SELECT * FROM t_sys_user_role WHERE user_id=1 ORDER BY id"));
    }

    private UserSaveForm form(Long id, String username) {
        var form = new UserSaveForm();
        form.setId(id);
        form.setUsername(username);
        form.setName("生命周期测试用户");
        form.setNumber("lifecycle-new-user");
        form.setPassword(id == null ? "lifecycle-test-password" : null);
        if (id != null) {
            form.setVersion(mapper.selectById(id).getVersion());
        }
        return form;
    }

    private void assertDenied(Runnable command) {
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertThrows(BizException.class, command::run).getCode());
    }
}
