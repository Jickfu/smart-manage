package sm.domain.sys.base.role.service;

import java.util.List;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.service.RoleDataScopeParticipantImpl;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.role.mapper.RoleDefaultMapper;
import sm.domain.sys.base.role.mapper.RoleMapper;
import sm.domain.sys.base.role.mapper.RolePermissionMapper;
import sm.domain.sys.base.role.model.form.RoleDataScopeAssignForm;
import sm.domain.sys.base.role.model.form.RoleDataScopeRuleForm;
import sm.domain.sys.base.role.model.form.RoleDefaultSaveForm;
import sm.domain.sys.base.role.model.form.RolePermissionAssignForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 使用迁移后的真实表、MyBatis Mapper 和 Spring 事务代理验证整体替换，而非等价 SQL 模型。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class RolePermissionConcurrencyPostgresTests {
    private static final long ROLE_ID = -9200001L;
    private JdbcTemplate jdbc;
    private PostgresWriteFixture database;
    private RoleTxService service;
    private RoleMapper roleMapper;
    private RoleDefaultMapper defaultReader;
    private AppMapper appReader;
    private MenuMapper menuReader;
    private PermissionMapper permissionReader;
    private RoleDataScopeMapper scopeReader;
    private List<Long> permissions;

    @BeforeEach
    void setUp() throws Exception {
        database = new PostgresWriteFixture(RoleMapper.class, AppMapper.class, MenuMapper.class, PermissionMapper.class, RoleDataScopeMapper.class, RoleDataScopeOrgMapper.class, RoleDefaultMapper.class, RolePermissionMapper.class);
        jdbc = database.jdbc;
        var session = database.session("mapper/sys/base/role/RoleMapper.xml",
                "mapper/sys/base/role/RoleDefaultMapper.xml",
                "mapper/sys/base/permission/PermissionMapper.xml",
                "mapper/sys/base/datascope/RoleDataScopeMapper.xml",
                "mapper/common/ListSqlQueryMapper.xml",
                "mapper/sys/base/app/AppMapper.xml",
                "mapper/sys/base/menu/MenuMapper.xml");
        roleMapper = session.getMapper(RoleMapper.class);
        defaultReader = session.getMapper(RoleDefaultMapper.class);
        appReader = session.getMapper(AppMapper.class);
        menuReader = session.getMapper(MenuMapper.class);
        permissionReader = session.getMapper(PermissionMapper.class);
        scopeReader = session.getMapper(RoleDataScopeMapper.class);
        var target = new RoleTxService(session.getMapper(RoleMapper.class), session.getMapper(RoleDefaultMapper.class),
                session.getMapper(RolePermissionMapper.class),
                new RoleDataScopeParticipantImpl(scopeReader, session.getMapper(RoleDataScopeOrgMapper.class)));
        var proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(database.transaction.getTransactionManager(), new AnnotationTransactionAttributeSource()));
        service = (RoleTxService) proxy.getProxy();
        jdbc.update("INSERT INTO t_sys_role(id, name, number, version) VALUES (?, '权限并发测试', 'verify-role-lock', 0)", ROLE_ID);
        permissions = jdbc.queryForList("SELECT id FROM t_sys_permission ORDER BY id LIMIT 2", Long.class);
        assertEquals(2, permissions.size());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE t_sys_role_default SET role_id=NULL WHERE id=1");
        jdbc.update("DELETE FROM t_sys_user_role WHERE user_id=-9200002");
        jdbc.update("DELETE FROM t_sys_user_assignment WHERE user_id=-9200002");
        jdbc.update("DELETE FROM t_sys_user WHERE id=-9200002");
        jdbc.update("DELETE FROM t_sys_org WHERE id=-9200004");
        jdbc.update("DELETE FROM t_sys_role_perms WHERE role_id IN (?, -9200003)", ROLE_ID);
        jdbc.update("DELETE FROM t_sys_role WHERE id=-9200003");
        jdbc.update("DELETE FROM t_sys_role WHERE id=?", ROLE_ID);
    }

    @Test
    void administratorConfigPermissionsAllowRevocationButNotNewGrants() {
        var options = permissionReader.selectAll();
        var restricted = options.stream().filter(item -> item.isAdministratorOnly()).toList();
        assertEquals(12, restricted.size());
        var password = restricted.stream().filter(item -> item.getNumber().equals("sys:base:password-config:detail")).findFirst().orElseThrow().getId();
        var storage = options.stream().filter(item -> item.getNumber().equals("sys:base:file-config:detail")).findFirst().orElseThrow();
        assertFalse(storage.isAdministratorOnly());
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class,
                () -> service.assignPermissions(form(List.of(), List.of(password)))).getCode());
        jdbc.update("INSERT INTO t_sys_role_perms(id, role_id, permission_id) VALUES (-9200033, ?, ?)", ROLE_ID, password);
        service.assignPermissions(form(List.of(password), List.of(password, storage.getId())));
        service.assignPermissions(form(List.of(password, storage.getId()), List.of(storage.getId())));
        assertEquals(List.of(storage.getId()), currentPermissions());
    }

    @Test
    void concurrentChangesWithEmptyBaselineRejectSecondWriter() {
        var granted = List.of(permissions.getFirst());
        var second = form(List.of(), List.of(permissions.getLast()));
        var error = assertThrows(ExecutionException.class, () -> database.verifyContention(
                () -> service.assignPermissions(form(List.of(), granted)), () -> service.assignPermissions(second)));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertInstanceOf(BizException.class, error.getCause()).getCode());
        assertEquals(granted, currentPermissions());
    }

    @Test
    void clearingDefaultRolePermissionsRejectsStaleGrantUntilRefreshed() {
        setDefault(ROLE_ID);
        var original = List.of(permissions.getFirst());
        service.assignPermissions(form(List.of(), original));
        service.assignPermissions(form(original, List.of()));
        var conflict = assertThrows(BizException.class, () -> service.assignPermissions(form(original, permissions)));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), conflict.getCode());
        assertTrue(currentPermissions().isEmpty());

        var intended = List.of(permissions.getLast());
        service.assignPermissions(form(currentPermissions(), intended));
        assertEquals(intended, currentPermissions());
    }

    @Test
    void concurrentDeleteWaitsForReplacementAndLeavesNoOrphans() throws Exception {
        database.verifyContention(() -> service.assignPermissions(form(List.of(), permissions)), () -> service.deleteById(ROLE_ID));
        assertTrue(currentPermissions().isEmpty());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_role WHERE id=?", Integer.class, ROLE_ID));
    }

    @Test
    void failedInsertRollsBackDeletionThroughActualTransactionProxy() {
        service.assignPermissions(form(List.of(), permissions));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.assignPermissions(form(permissions.reversed(), List.of(-99999999L))));
        assertEquals(permissions, currentPermissions());
    }

    @Test
    void invalidOrganizationRollsBackRoleAndRulesTogether() {
        var rule = new RoleDataScopeRuleForm();
        rule.setResourceType("verify.test");
        rule.setScopeType("CUSTOM_ORGS");
        rule.setOrgIds(List.of(1L));
        var form = new RoleDataScopeAssignForm();
        form.setRoleId(ROLE_ID);
        form.setVersion(0);
        form.setDefaultDataScope("ORG");
        form.setRules(List.of(rule));
        service.assignDataScopes(form);

        rule.setOrgIds(List.of(-999L));
        form.setVersion(1);
        form.setDefaultDataScope("ALL");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.assignDataScopes(form));
        var saved = roleMapper.selectById(ROLE_ID);
        assertEquals("ORG", saved.getDefaultDataScope());
        assertEquals(1, saved.getVersion());
        assertEquals(List.of(1L), jdbc.queryForList("""
                SELECT detail.org_id FROM t_sys_role_data_scope_org detail
                JOIN t_sys_role_data_scope rule ON rule.id = detail.scope_rule_id
                WHERE rule.role_id = ?
                """, Long.class, ROLE_ID));
    }

    @Test
    void defaultRoleAppliesDynamicallyAndPreservesManualAssignments() {
        jdbc.update("INSERT INTO t_sys_role(id,name,number,version,default_data_scope) VALUES (-9200003,'新默认','verify-new-default',0,'ORG')");
        jdbc.update("INSERT INTO t_sys_user(id,username,name,number,enabled,password) VALUES (-9200002,'verify-default-user','默认测试','verify-default-user',true,'')");
        jdbc.update("INSERT INTO t_sys_org(id,name,number,parent_id,number_path,name_path,org_type) VALUES (-9200004,'默认测试组织','verify-default-org',1,'SM/verify-default-org','SM/默认测试组织','DEPARTMENT')");
        jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,is_primary,position) VALUES (-9200005,-9200002,1,true,'测试'),(-9200006,-9200002,-9200004,false,'测试')");
        assertEquals(List.of(), roleMapper.selectUserRoleNumbers(-9200002L, 1L));
        // 使用真实菜单入口权限，同时验证应用、菜单与接口权限使用相同有效角色。
        service.assignPermissions(form(List.of(), List.of(10015L)));
        setDefault(ROLE_ID);
        assertEquals(ROLE_ID, defaultReader.selectConfiguration().getRole().getId());
        database.transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,enabled,password) VALUES (-9200008,'verify-new-user','新用户','verify-new-user',true,'')");
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,is_primary,position) VALUES (-9200009,-9200008,1,true,'测试')");
            assertEquals(List.of("verify-role-lock"), roleMapper.selectUserRoleNumbers(-9200008L, 1L));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_user_role WHERE user_id=-9200008", Integer.class));
            status.setRollbackOnly();
        });
        assertEquals(List.of("verify-role-lock"), roleMapper.selectUserRoleNumbers(-9200002L, 1L));
        assertEquals(List.of("verify-role-lock"), roleMapper.selectUserRoleNumbers(-9200002L, -9200004L));
        assertEquals(List.of(), roleMapper.selectUserRoleNumbers(-9200002L, -999L));
        // 历史授予的管理员专属菜单既不下发，也不能产生有效操作权限。
        var passwordId = jdbc.queryForObject("SELECT id FROM t_sys_permission WHERE number='sys:base:password-config:detail'", Long.class);
        jdbc.update("INSERT INTO t_sys_role_perms(id, role_id, permission_id) VALUES (-9200033, ?, ?)", ROLE_ID, passwordId);
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, 1L, "sys:base:password-config:").isEmpty());
        assertFalse(menuReader.selectUserMenus(-9200002L, 1L, 31L, false).stream().anyMatch(menu -> passwordId.equals(menu.getPermissionId())));
        assertTrue(menuReader.selectUserMenus(-9200002L, 1L, 31L, true).stream().anyMatch(menu -> passwordId.equals(menu.getPermissionId())));
        jdbc.update("DELETE FROM t_sys_role_perms WHERE role_id=? AND permission_id=?", ROLE_ID, passwordId);
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, 1L, null).contains("sys:base:role:listPage"));
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, 1L, "sys:base:role:").contains("sys:base:role:listPage"));
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, 1L, "sys:base:rol_:").isEmpty());
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, 1L, "sys:base:%:").isEmpty());
        assertFalse(appReader.selectUserDomainApps(-9200002L, 1L).isEmpty());
        assertFalse(menuReader.selectUserMenus(-9200002L, 1L, 31L, false).isEmpty());
        assertTrue(appReader.selectUserDomainApps(-9200002L, -999L).isEmpty());
        assertTrue(menuReader.selectUserMenus(-9200002L, -999L, 31L, false).isEmpty());
        assertEquals(1, scopeReader.selectEffectiveRules(-9200002L, 1L, "verify.default", "VIEW").size());
        assertThrows(BizException.class, () -> service.deleteById(ROLE_ID));
        assertThrows(BizException.class, () -> service.deleteByIds(List.of(-9200003L, ROLE_ID)));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_role WHERE id=-9200003", Integer.class));
        jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-9200007,-9200002,1,?)", ROLE_ID);
        assertEquals(1, roleMapper.selectUserRoleNumbers(-9200002L, 1L).size());
        setDefault(-9200003L);
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, -9200004L, null).isEmpty());
        assertTrue(menuReader.selectUserMenus(-9200002L, -9200004L, 31L, false).isEmpty());
        assertTrue(appReader.selectUserDomainApps(-9200002L, -9200004L).isEmpty());
        assertEquals(2, roleMapper.selectUserRoleNumbers(-9200002L, 1L).size());
        assertEquals(List.of("verify-new-default"), roleMapper.selectUserRoleNumbers(-9200002L, -9200004L));
        var scopes = scopeReader.selectEffectiveRules(-9200002L, 1L, "verify.default", "VIEW");
        assertEquals(2, scopes.size());
        assertTrue(scopes.stream().anyMatch(rule -> "ORG".equals(rule.getScopeType())));
        setDefault(null);
        assertNull(defaultReader.selectConfiguration().getRole());
        // 后一角色仍有手工用户关系，外键拒绝必须回滚前一角色已完成的删除。
        assertThrows(RuntimeException.class, () -> service.deleteByIds(List.of(-9200003L, ROLE_ID)));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_role WHERE id=-9200003", Integer.class));
        assertEquals(List.of("verify-role-lock"), roleMapper.selectUserRoleNumbers(-9200002L, 1L));
        assertEquals(List.of(), roleMapper.selectUserRoleNumbers(-9200002L, -9200004L));
        setDefault(-9200003L);
        jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-9200010,-9200002,-9200004,?)", ROLE_ID);
        assertEquals(2, roleMapper.selectUserRoleNumbers(-9200002L, -9200004L).size());
        assertFalse(permissionReader.selectUserPermissionNumbers(-9200002L, -9200004L, null).isEmpty());
        jdbc.update("UPDATE t_sys_org SET enabled=false WHERE id=-9200004");
        assertEquals(List.of(), roleMapper.selectUserRoleNumbers(-9200002L, -9200004L));
        assertTrue(permissionReader.selectUserPermissionNumbers(-9200002L, -9200004L, null).isEmpty());
        assertTrue(scopeReader.selectEffectiveRules(-9200002L, -9200004L, "verify.default", "VIEW").isEmpty());
        jdbc.update("UPDATE t_sys_org SET enabled=false, archived=true, archived_at=CURRENT_TIMESTAMP WHERE id=-9200004");
        assertEquals(List.of(), roleMapper.selectUserRoleNumbers(-9200002L, -9200004L));
        jdbc.update("UPDATE t_sys_org SET enabled=true, archived=false, archived_at=NULL WHERE id=-9200004");
        assertEquals(2, roleMapper.selectUserRoleNumbers(-9200002L, -9200004L).size());
        jdbc.update("DELETE FROM t_sys_user_assignment WHERE user_id=-9200002 AND org_id=-9200004");
        assertEquals(List.of(), roleMapper.selectUserRoleNumbers(-9200002L, -9200004L));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM t_sys_user_role WHERE user_id=-9200002", Integer.class));
    }

    @Test
    void invalidAndRolledBackChangesDoNotAlterDefaultRole() {
        var before = defaultForm(ROLE_ID);
        var missing = defaultForm(-99999999L);
        assertThrows(BizException.class, () -> service.setDefault(missing));
        assertNull(jdbc.queryForObject("SELECT role_id FROM t_sys_role_default WHERE id=1", Long.class));
        assertThrows(IllegalStateException.class, () -> database.transaction.executeWithoutResult(status -> {
            service.setDefault(before);
            throw new IllegalStateException("验证整体回滚");
        }));
        assertNull(jdbc.queryForObject("SELECT role_id FROM t_sys_role_default WHERE id=1", Long.class));
        service.setDefault(before);
        assertThrows(BizException.class, () -> service.setDefault(before));
        // 数据库自身限制单例且外键禁止绕过业务命令删除默认角色。
        assertThrows(RuntimeException.class, () -> jdbc.update("INSERT INTO t_sys_role_default(id,version) VALUES (2,0)"));
        assertThrows(RuntimeException.class, () -> jdbc.update("DELETE FROM t_sys_role WHERE id=?", ROLE_ID));
    }

    @Test
    void concurrentDefaultChangesRejectStaleSnapshotAfterLockWait() throws Exception {
        var snapshot = defaultForm(ROLE_ID);
        var error = assertThrows(ExecutionException.class, () -> database.verifyContention(
                () -> service.setDefault(snapshot), () -> service.setDefault(snapshot)));
        assertInstanceOf(BizException.class, error.getCause());
        assertEquals(ROLE_ID, jdbc.queryForObject("SELECT role_id FROM t_sys_role_default WHERE id=1", Long.class));
    }

    private void setDefault(Long roleId) {
        service.setDefault(defaultForm(roleId));
    }

    private RoleDefaultSaveForm defaultForm(Long roleId) {
        var result = new RoleDefaultSaveForm();
        result.setRoleId(roleId);
        result.setPreviousRoleId(jdbc.queryForObject("SELECT role_id FROM t_sys_role_default WHERE id=1", Long.class));
        result.setVersion(jdbc.queryForObject("SELECT version FROM t_sys_role_default WHERE id=1", Integer.class));
        return result;
    }

    private List<Long> currentPermissions() {
        return jdbc.queryForList("SELECT permission_id FROM t_sys_role_perms WHERE role_id=? ORDER BY permission_id", Long.class, ROLE_ID);
    }

    private RolePermissionAssignForm form(List<Long> expected, List<Long> values) {
        var form = new RolePermissionAssignForm();
        form.setRoleId(ROLE_ID);
        form.setExpectedPermissionIds(expected);
        form.setPermissionIds(values);
        return form;
    }
}
