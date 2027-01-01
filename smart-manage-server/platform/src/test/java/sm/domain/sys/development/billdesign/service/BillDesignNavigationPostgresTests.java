package sm.domain.sys.development.billdesign.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchItemVO;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.constant.BillObjectPermission;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillDesignNavigationPostgresTests {
    @Test
    void designerIsAnAdministratorOnlyRootPageOfDevelopment() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class, MenuMapper.class, PermissionMapper.class, UserHomeQuickLaunchMapper.class);
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml",
                "mapper/sys/base/menu/MenuMapper.xml", "mapper/sys/base/permission/PermissionMapper.xml", "mapper/sys/base/user/UserHomeQuickLaunchMapper.xml");
        var apps = session.getMapper(AppMapper.class);
        var menus = session.getMapper(MenuMapper.class);
        var permissions = session.getMapper(PermissionMapper.class);
        var shortcuts = session.getMapper(UserHomeQuickLaunchMapper.class);
        var app = apps.selectAppByNumber("development");
        assertThat(app.getDomainNumber()).isEqualTo("sys");
        var entries = menus.selectUserMenus(1L, 1L, app.getId(), true).stream().filter(menu -> "bill_design".equals(menu.getNumber())).toList();
        assertThat(entries).singleElement().satisfies(menu -> {
            assertThat(menu.getParentId()).isZero();
            assertThat(menu.getComponent()).isEqualTo("sys/development/bill-design");
            assertThat(menu.getPath()).isEqualTo("/sys/development/bill-design");
        });
        assertThat(menus.selectUserMenus(1L, 1L, apps.selectAppByNumber("base").getId(), true))
                .extracting(MenuEntity::getNumber).doesNotContain("bill_design");
        assertThat(shortcuts.selectAccessibleOptions(1L, 1L, true, app.getId())).extracting(QuickLaunchItemVO::getMenuNumber).contains("bill_design");
        var designer = entries.getFirst();
        var jdbc = database.jdbc;
        var catalog = menus.selectUserMenus(1L, 1L, app.getId(), true).stream()
                .filter(menu -> "bill_object".equals(menu.getNumber())).findFirst().orElseThrow();
        assertThat(catalog.getParentId()).isZero();
        assertThat(catalog.getComponent()).isEqualTo("sys/development/bill-object");
        assertThat(jdbc.queryForObject("SELECT number FROM t_sys_permission WHERE id=?", String.class, catalog.getPermissionId())).isEqualTo(BillObjectPermission.LIST);
        assertThat(jdbc.queryForList("SELECT number FROM t_sys_permission WHERE feature_id=? AND administrator_only", String.class, catalog.getFeatureId()))
                .containsExactlyInAnyOrder(BillObjectPermission.LIST, BillObjectPermission.DETAIL);
        assertThat(jdbc.queryForObject("SELECT number FROM t_sys_permission WHERE id=?", String.class, designer.getPermissionId())).isEqualTo(BillDesignPermission.LIST);
        assertThat(jdbc.queryForList("""
                SELECT p.number FROM t_sys_permission p JOIN t_sys_feature f ON f.id=p.feature_id
                WHERE f.id=? AND f.app_id=? AND f.feature_key='sys/development/bill-design' AND p.administrator_only
                """, String.class, designer.getFeatureId(), app.getId())).containsExactlyInAnyOrder(
                BillDesignPermission.LIST, BillDesignPermission.DETAIL, BillDesignPermission.SAVE,
                BillDesignPermission.PLAN, BillDesignPermission.PUBLISH, BillDesignPermission.CATALOG,
                BillDesignPermission.FIELD_ACCESS, BillDesignPermission.SAVE_FIELD_ACCESS,
                BillDesignPermission.TEMPLATES, BillDesignPermission.MANAGE_TEMPLATES,
                BillDesignPermission.BACKFILL, BillDesignPermission.SAMPLES);

        // 即使角色被误写入设计器权限，普通用户也不能通过应用列表、菜单或快速发起访问设计器。
        long userId = -9461210L;
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password,enabled) VALUES (?,'designer-reader','设计器测试','designer-reader','',true)", userId);
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,is_primary,position) VALUES (-9461210,?,1,true,'测试')", userId);
            jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (-9461210,'设计器测试','designer-reader')");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-9461210,?,1,-9461210)", userId);
            assertThat(jdbc.update("INSERT INTO t_sys_role_perms(id,role_id,permission_id) SELECT -id,-9461210,id FROM t_sys_permission WHERE feature_id IN (?,?)", designer.getFeatureId(), catalog.getFeatureId())).isEqualTo(14);
            assertThat(apps.selectUserAppByNumber(userId, 1L, "development")).isNull();
            assertThat(permissions.selectUserPermissionNumbers(userId, 1L, "sys:development")).isEmpty();
            assertThat(menus.selectUserMenus(userId, 1L, app.getId(), false)).isEmpty();
            assertThat(shortcuts.selectAccessibleOptions(userId, 1L, false, app.getId())).isEmpty();
        });
    }
}
