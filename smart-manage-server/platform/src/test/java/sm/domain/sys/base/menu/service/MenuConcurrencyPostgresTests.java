package sm.domain.sys.base.menu.service;

import java.util.List;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.domain.service.DomainReferenceService;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.menu.contract.MenuOwnership;
import sm.domain.sys.base.menu.converter.MenuConverter;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuListForm;
import sm.domain.sys.base.menu.model.form.MenuOptionForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.permission.model.form.PermissionListForm;
import sm.domain.sys.base.permission.model.form.PermissionOwnerForm;
import sm.domain.sys.base.permission.model.form.PermissionSaveForm;
import sm.domain.sys.base.permission.service.PermissionReferenceService;
import sm.domain.sys.base.permission.service.PermissionService;
import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchItemVO;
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
import static org.mockito.Mockito.when;

/** 在实际菜单表上验证父子写入串行，以及快捷入口与导航使用同一可见范围。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MenuConcurrencyPostgresTests {
    private static final long GROUP_ID = 9400171L;
    private static final long USER_ID = -9400171L;
    private static final long PERMISSION_ID = -9400171L;
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private PostgresWriteFixture database;
    private JdbcTemplate jdbc;
    private MenuMapper menus;
    private UserHomeQuickLaunchMapper shortcuts;
    private MenuTxService service;
    private MenuService management;
    private PermissionService permissions;

    @BeforeEach
    void setUp() throws Exception {
        database = new PostgresWriteFixture(MenuMapper.class, PermissionMapper.class, FeatureMapper.class, AppMapper.class, UserHomeQuickLaunchMapper.class);
        jdbc = database.jdbc;
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/permission/PermissionMapper.xml",
                "mapper/sys/base/feature/FeatureMapper.xml", "mapper/sys/base/menu/MenuMapper.xml", "mapper/sys/base/user/UserHomeQuickLaunchMapper.xml");
        menus = session.getMapper(MenuMapper.class);
        shortcuts = session.getMapper(UserHomeQuickLaunchMapper.class);
        // 通过权限模块公开入口发起转属，两个写事务由 verifyContention 分别控制。
        context.registerBean(PermissionMapper.class, () -> session.getMapper(PermissionMapper.class));
        context.registerBean(AppReferenceService.class, () -> new AppReferenceService(session.getMapper(AppMapper.class)));
        context.registerBean(FeatureReferenceService.class, () -> new FeatureReferenceService(session.getMapper(FeatureMapper.class)));
        context.scan(PermissionService.class.getPackageName());
        context.refresh();
        permissions = context.getBean(PermissionService.class);
        var currentUser = mock(CurrentUserContext.class);
        when(currentUser.isLogin()).thenReturn(true);
        when(currentUser.getUserId()).thenReturn(1L);
        service = new MenuTxService(new MenuWriter(currentUser, menus, context.getBean(PermissionReferenceService.class),
                context.getBean(FeatureReferenceService.class), new MenuPageCatalog(), mock(MenuOwnership.class)), context.getBean(AppReferenceService.class));
        management = new MenuService(currentUser, menus, context.getBean(AppReferenceService.class), mock(DomainReferenceService.class),
                context.getBean(FeatureReferenceService.class), context.getBean(PermissionReferenceService.class), service, Mappers.getMapper(MenuConverter.class));
        jdbc.update("INSERT INTO t_sys_menu(id,number,name,level,app_id,permission_id) VALUES (?,'verify_group','并发测试分组',0,31,10030)", GROUP_ID);
    }

    @AfterEach
    void cleanUp() {
        context.close();
        jdbc.update("DELETE FROM t_sys_menu WHERE id = ? OR parent_id = ?", GROUP_ID, GROUP_ID);
        jdbc.update("DELETE FROM t_sys_permission WHERE id = ?", PERMISSION_ID);
    }

    @Test
    void menuEditOptionsRespectOwnerAndVisibilityWithoutLosingExistingReferences() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var form = new MenuOptionForm();
            form.setKeyword("base");
            assertTrue(management.appOptions(form).getRecords().stream().anyMatch(app -> app.getId() == 31L));
            form.setAppId(31L);
            form.setKeyword("verify_group");
            assertEquals(GROUP_ID, management.parentOptions(form).getRecords().getFirst().getId());
            form.setExcludeId(GROUP_ID);
            assertTrue(management.parentOptions(form).getRecords().isEmpty());
            form.setKeyword("sys/base/role");
            var feature = management.featureOptions(form).getRecords().getFirst();
            assertEquals("sys/base/role", feature.getFeatureKey());
            assertEquals(feature.getNumber(), feature.getFeatureKey());
            form.setAppId(32L);
            assertTrue(management.featureOptions(form).getRecords().isEmpty());
            form.setFeatureId(feature.getId());
            form.setKeyword("sys:base:role:listPage");
            assertTrue(management.permissionOptions(form).getRecords().isEmpty());
            form.setAppId(31L);
            assertEquals(10015L, management.permissionOptions(form).getRecords().getFirst().getId());
            form.setFeatureId(null);
            form.setAppLevel(true);
            assertTrue(management.permissionOptions(form).getRecords().isEmpty());
            form.setKeyword("sys:base:access");
            assertEquals(10030L, management.permissionOptions(form).getRecords().getFirst().getId());

            var edit = page();
            Long id = service.save(edit);
            jdbc.update("UPDATE t_sys_feature SET visible=false WHERE id=?", feature.getId());
            form.setKeyword("sys/base/role");
            assertTrue(management.featureOptions(form).getRecords().isEmpty());
            var create = page();
            create.setNumber("another_page");
            var hidden = assertThrows(BizException.class, () -> service.save(create));
            assertEquals(ResultEnum.PARAM_ERROR.getCode(), hidden.getCode());
            assertEquals(feature.getFeatureKey(), management.detail(id).getFeature().getFeatureKey());
            edit.setId(id);
            edit.setVersion(0);
            edit.setName("历史菜单仍可维护");
            assertEquals(id, service.save(edit));
        });
    }

    @Test
    void parentFilterAndVersionedCommandsRespectSelectionAndDoNotCascade() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long pageId = service.save(page());
            var query = new MenuListForm();
            query.setParentId(GROUP_ID);
            var children = management.listPage(query).getRecords();
            assertEquals(1, children.size());
            assertEquals(pageId, children.getFirst().getId());
            query.setParentId(0L);
            assertTrue(management.listPage(query).getRecords().stream().allMatch(menu -> menu.getParentId() == 0L));

            var group = new MenuCommandForm(GROUP_ID, 0);
            var child = new MenuCommandForm(pageId, 0);
            management.disable(List.of(group, child));
            var disabled = menus.selectById(pageId);
            assertFalse(disabled.getEnabled());
            assertEquals(1, disabled.getVersion());
            assertEquals(1L, disabled.getUpdateUser());
            assertNotNull(disabled.getUpdateTime());
            var disabledPage = new MenuCommandForm(pageId, 1);
            var disabledGroup = new MenuCommandForm(GROUP_ID, 1);
            management.disable(List.of(disabledPage));
            assertEquals(1, menus.selectById(pageId).getVersion());
            var stale = assertThrows(BizException.class, () -> management.enable(List.of(disabledPage, group)));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), stale.getCode());
            assertFalse(menus.selectById(pageId).getEnabled());
            assertThrows(BizException.class, () -> management.deleteById(disabledGroup));
            assertEquals(2, groupAndPageCount());
            management.deleteById(disabledPage);
            management.deleteById(disabledGroup);
            assertEquals(0, groupAndPageCount());
        });
    }

    @Test
    void waitingDeleteRejectsVersionConfirmedBeforeStatusChange() throws Exception {
        var original = new MenuCommandForm(GROUP_ID, 0);
        database.verifyContention(() -> management.disable(List.of(original)), () -> {
            var error = assertThrows(BizException.class, () -> management.deleteById(original));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), error.getCode());
        });
        assertEquals(1, menus.selectById(GROUP_ID).getVersion());
    }

    @Test
    void permissionListIntersectsDomainAndApplicationScopes() {
        var filter = new PermissionListForm();
        filter.setKeyword(newPermissionMove().getNumber());
        filter.setAppId(31L);
        filter.setDomainId(4L);
        assertEquals(PERMISSION_ID, permissions.listPage(filter).getRecords().getFirst().getId());
        filter.setDomainId(-1L);
        assertTrue(permissions.listPage(filter).getRecords().isEmpty());
        filter.setDomainId(4L);
        filter.setAppId(32L);
        assertTrue(permissions.listPage(filter).getRecords().isEmpty());
    }

    @Test
    void applicationOwnerAndFeatureOwnerAreMutuallyExclusiveAndQueryable() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var change = newPermissionMove();
            change.setAppId(31L);
            change.setFeatureId(null);
            permissions.save(change);

            var detail = permissions.detail(PERMISSION_ID);
            assertNull(detail.getFeature());
            assertEquals(31L, detail.getApp().getId());
            assertEquals("CUSTOM", detail.getSource());
            assertFalse(detail.isReferenced());
            var list = new PermissionListForm();
            list.setAppId(31L);
            list.setAppLevel(true);
            list.setKeyword(change.getNumber());
            assertEquals(PERMISSION_ID, permissions.listPage(list).getRecords().getFirst().getId());

            var owners = new PermissionOwnerForm();
            owners.setAppId(31L);
            owners.setDomainId(4L);
            var app = permissions.selectOwners(owners).getRecords().getFirst();
            assertEquals(31L, app.getAppId());
            assertNull(app.getFeatureId());
            owners.setKeyword("sys/base/user");
            var feature = permissions.selectOwners(owners).getRecords().getFirst();
            assertEquals("sys/base/user", feature.getFeatureKey());
            assertTrue(permissions.catalog().stream().anyMatch(owner -> owner.getAppId().equals(31L) && owner.getFeatureId() == null));
            owners.setDomainId(-1L);
            assertTrue(permissions.selectOwners(owners).getRecords().isEmpty());
        });
    }

    @Test
    void unboundApplicationPermissionMovesToFeatureInOneVersionedUpdate() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var change = newPermissionMove();
            jdbc.update("UPDATE t_sys_permission SET feature_id=NULL, app_id=31 WHERE id=?", PERMISSION_ID);

            permissions.save(change);

            var moved = context.getBean(PermissionMapper.class).selectById(PERMISSION_ID);
            assertNull(moved.getAppId());
            assertEquals(change.getFeatureId(), moved.getFeatureId());
            assertEquals(1, moved.getVersion());
            var conflict = assertThrows(BizException.class, () -> permissions.save(change));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), conflict.getCode());
        });
    }

    @Test
    void permissionAssignedToRoleCannotChangeFeature() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var change = newPermissionMove();
            jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (-9400182,'权限引用测试','verify-bound-permission')");
            jdbc.update("INSERT INTO t_sys_role_perms(id,role_id,permission_id) VALUES (-9400182,-9400182,?)", PERMISSION_ID);

            assertTrue(permissions.detail(PERMISSION_ID).isReferenced());
            var conflict = assertThrows(BizException.class, () -> permissions.save(change));
            assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), conflict.getCode());
            assertTrue(conflict.getMsg().contains("请先撤销角色授权"));
        });
    }

    @Test
    void pageCreationWaitsForApplicationBeforeLockingItsParent() throws Exception {
        // 模拟工作台已锁应用、即将锁整棵菜单树的时刻。基础设置不能先占住分组再等待应用外键。
        database.verifyContention(this::lockApplication, () -> service.save(page()),
                () -> assertEquals(GROUP_ID, jdbc.queryForObject("SELECT id FROM t_sys_menu WHERE id=? FOR UPDATE NOWAIT", Long.class, GROUP_ID)));
        assertEquals(2, groupAndPageCount());
    }

    @Test
    void permissionTransferWaitsForApplicationBeforeLockingThePermission() throws Exception {
        var change = newPermissionMove();
        change.setFeatureId(null);
        change.setAppId(31L);
        // 编排应用新页面时仍须能锁定草稿使用的权限。此时权限尚未绑定到正式菜单。
        database.verifyContention(this::lockApplication, () -> permissions.save(change),
                () -> assertEquals(PERMISSION_ID, jdbc.queryForObject("SELECT id FROM t_sys_permission WHERE id=? FOR UPDATE NOWAIT", Long.class, PERMISSION_ID)));
        assertEquals(31L, permissions.detail(PERMISSION_ID).getApp().getId());
    }

    private void lockApplication() {
        jdbc.queryForObject("SELECT id FROM t_sys_app WHERE id=31 FOR UPDATE", Long.class);
    }

    @Test
    void permissionMoveWaitsForMenuBindingAndIncludesDisabledMenus() throws Exception {
        var change = newPermissionMove();
        var page = page();
        page.setPermissionId(PERMISSION_ID);

        database.verifyContention(() -> service.updateEnabled(List.of(new MenuCommandForm(service.save(page), 0)), false), () -> {
            var error = assertThrows(BizException.class, () -> permissions.save(change));
            assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), error.getCode());
        });

        assertTrue(permissions.detail(PERMISSION_ID).isReferenced());
        change.setFeatureId(page.getFeatureId());
        change.setName("权限改名");
        database.transaction.executeWithoutResult(status -> permissions.save(change));
        assertEquals("权限改名", permissions.detail(PERMISSION_ID).getName());
    }

    @Test
    void menuBindingWaitsForPermissionMoveAndRejectsPreviousFeature() throws Exception {
        var change = newPermissionMove();
        var page = page();
        page.setPermissionId(PERMISSION_ID);

        database.verifyContention(() -> permissions.save(change), () -> {
            var error = assertThrows(BizException.class, () -> service.save(page));
            assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());
        });
        assertEquals(1, groupAndPageCount());
    }

    private PermissionSaveForm newPermissionMove() {
        jdbc.update("INSERT INTO t_sys_permission(id,name,number,feature_id,source) VALUES (?,'菜单测试权限','verify-menu',?,'CUSTOM')",
                PERMISSION_ID, page().getFeatureId());
        var change = new PermissionSaveForm();
        change.setId(PERMISSION_ID);
        change.setName("菜单测试权限");
        change.setNumber("verify-menu");
        change.setFeatureId(450000000000000012L);
        change.setVersion(0);
        return change;
    }

    @Test
    void deletingGroupWaitsForPageCreationAndRechecksChildren() {
        var error = assertThrows(ExecutionException.class, () -> database.verifyContention(
                () -> service.save(page()), () -> service.deleteById(new MenuCommandForm(GROUP_ID, 0))));
        assertEquals(ResultEnum.FOREIGN_KEY_CONFLICT.getCode(), assertInstanceOf(BizException.class, error.getCause()).getCode());
        assertEquals(2, groupAndPageCount());
    }

    @Test
    void creatingPageWaitsForGroupDeletionAndRejectsMissingParent() {
        var error = assertThrows(ExecutionException.class, () -> database.verifyContention(
                () -> service.deleteById(new MenuCommandForm(GROUP_ID, 0)), () -> service.save(page())));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertInstanceOf(BizException.class, error.getCause()).getCode());
        assertEquals(0, groupAndPageCount());
    }

    @Test
    void shortcutsRequireVisiblePageAndGroupWhilePreservingPreferences() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long pageId = service.save(page());
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (?,'verify-menu','菜单测试','verify-menu','')", USER_ID);
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,is_primary,position) VALUES (-9400171,?,1,true,'测试')", USER_ID);
            jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (-9400171,'菜单测试','verify-menu')");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-9400171,?,1,-9400171)", USER_ID);
            jdbc.update("INSERT INTO t_sys_role_perms(id,role_id,permission_id) VALUES (-9400171,-9400171,10015),(-9400172,-9400171,10030)");
            jdbc.update("INSERT INTO t_sys_user_home_quick_launch(id,user_id,scope_type,menu_id,seq) VALUES (-9400171,?,'SYSTEM',?,1)", USER_ID, pageId);
            assertEquals(List.of(pageId), visibleShortcuts(false));
            assertTrue(shortcuts.selectAccessibleOptions(USER_ID, 1L, false, null).stream()
                    .anyMatch(option -> pageId.equals(option.getMenuId()) && option.getGroupName() != null));
            assertTrue(shortcuts.selectAccessibleOptions(USER_ID, 1L, false, -1L).isEmpty());

            service.updateEnabled(List.of(new MenuCommandForm(GROUP_ID, 0)), false);
            assertTrue(visibleShortcuts(false).isEmpty());
            assertTrue(visibleShortcuts(true).isEmpty());
            service.updateEnabled(List.of(new MenuCommandForm(GROUP_ID, 1)), true);
            assertEquals(List.of(pageId), visibleShortcuts(false));
            jdbc.update("DELETE FROM t_sys_role_perms WHERE id=-9400172");
            assertTrue(visibleShortcuts(false).isEmpty());
            assertTrue(shortcuts.selectAccessibleOptions(USER_ID, 1L, false, 31L).stream()
                    .noneMatch(option -> pageId.equals(option.getMenuId())));
            assertEquals(List.of(pageId), visibleShortcuts(true));

            // 移至根级后不再需要分组权限。转换成分组后原偏好仍保留，但不再是可启动页面。
            var form = page();
            form.setId(pageId);
            form.setVersion(0);
            form.setParentId(0L);
            service.save(form);
            assertEquals(List.of(pageId), visibleShortcuts(false));
            form.setVersion(1);
            form.setLevel(MenuLevelEnum.CATEGORY);
            form.setFeatureId(null);
            form.setPermissionId(10030L);
            service.save(form);
            assertTrue(visibleShortcuts(true).isEmpty());
            assertEquals(List.of(pageId), shortcuts.selectMenuIds(USER_ID, HomeScopeEnum.SYSTEM, null));
        });
    }

    @Test
    void disabledApplicationOrDomainHidesRoutesAndShortcuts() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long pageId = service.save(page());
            jdbc.update("INSERT INTO t_sys_user_home_quick_launch(id,user_id,scope_type,menu_id,seq) VALUES (-9400171,1,'SYSTEM',?,1)", pageId);
            assertTrue(menus.selectUserMenus(1L, 1L, 31L, true).stream().anyMatch(menu -> pageId.equals(menu.getId())));
            assertTrue(shortcuts.selectCurrentUserItems(1L, 1L, true, HomeScopeEnum.SYSTEM, null).stream()
                    .anyMatch(item -> pageId.equals(item.getMenuId())));
            jdbc.update("UPDATE t_sys_app SET enabled=false WHERE id=31");
            assertUnavailable(pageId);
            jdbc.update("UPDATE t_sys_app SET enabled=true WHERE id=31");
            jdbc.update("UPDATE t_sys_domain SET enabled=false WHERE id=(SELECT domain_id FROM t_sys_app WHERE id=31)");
            assertUnavailable(pageId);
        });
    }

    private void assertUnavailable(Long pageId) {
        assertTrue(menus.selectUserMenus(1L, 1L, 31L, true).isEmpty());
        assertTrue(shortcuts.selectAccessibleOptions(1L, 1L, true, 31L).isEmpty());
        assertTrue(shortcuts.selectCurrentUserItems(1L, 1L, true, HomeScopeEnum.SYSTEM, null).stream()
                .noneMatch(item -> pageId.equals(item.getMenuId())));
    }

    private List<Long> visibleShortcuts(boolean administrator) {
        return shortcuts.selectCurrentUserItems(USER_ID, 1L, administrator, HomeScopeEnum.SYSTEM, null)
                .stream().map(QuickLaunchItemVO::getMenuId).toList();
    }

    private int groupAndPageCount() {
        return jdbc.queryForObject("SELECT count(*) FROM t_sys_menu WHERE id=? OR parent_id=?", Integer.class, GROUP_ID, GROUP_ID);
    }

    private MenuSaveForm page() {
        var form = new MenuSaveForm();
        form.setNumber("verify_child");
        form.setName("并发测试页面");
        form.setParentId(GROUP_ID);
        form.setAppId(31L);
        form.setLevel(MenuLevelEnum.PAGE);
        form.setTargetType(MenuTargetTypeEnum.INTERNAL_PAGE);
        form.setPath("/sys/base/role");
        form.setComponent("sys/base/role");
        form.setFeatureId(450000000000000013L);
        form.setPermissionId(10015L);
        return form;
    }
}
