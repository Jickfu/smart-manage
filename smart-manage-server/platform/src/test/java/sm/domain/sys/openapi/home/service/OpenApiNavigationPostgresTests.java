package sm.domain.sys.openapi.home.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.vo.QuickLaunchItemVO;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiNavigationPostgresTests {
    @Test
    void catalogReaderCanNavigateWithoutBaseAccessAndCannotTestOrSeeOtherPages() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class, MenuMapper.class, PermissionMapper.class, UserHomeQuickLaunchMapper.class);
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml",
                "mapper/sys/base/menu/MenuMapper.xml", "mapper/sys/base/permission/PermissionMapper.xml", "mapper/sys/base/user/UserHomeQuickLaunchMapper.xml");
        var apps = session.getMapper(AppMapper.class);
        var menus = session.getMapper(MenuMapper.class);
        var permissions = session.getMapper(PermissionMapper.class);
        var shortcuts = session.getMapper(UserHomeQuickLaunchMapper.class);
        long userId = -9432131L;
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            var jdbc = database.jdbc;
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password,enabled) VALUES (?,'openapi-reader','文档读者','openapi-reader','',true)", userId);
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,is_primary,position) VALUES (-9432131,?,1,true,'测试')", userId);
            jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (-9432131,'文档读者','openapi-reader')");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-9432131,?,1,-9432131)", userId);
            // 即使角色表被误写了管理员专属试调权限，普通用户的权限查询仍须排除该项。
            assertThat(jdbc.update("""
                    INSERT INTO t_sys_role_perms(id,role_id,permission_id)
                    SELECT -id,-9432131,id FROM t_sys_permission
                    WHERE number IN ('sys:openapi:catalog:listPage','sys:openapi:catalog:test')
                    """)).isEqualTo(2);
            var app = apps.selectUserAppByNumber(userId, 1L, "openapi");
            assertThat(app.getDomainNumber()).isEqualTo("sys");
            assertThat(apps.selectUserAppByNumber(userId, 1L, "base")).isNull();
            assertThat(permissions.selectUserPermissionNumbers(userId, 1L, "sys:openapi")).containsExactly("sys:openapi:catalog:listPage");
            assertThat(menus.selectUserMenus(userId, 1L, app.getId(), false)).singleElement().satisfies(menu -> {
                assertThat(menu.getParentId()).isZero();
                assertThat(menu.getComponent()).isEqualTo("sys/openapi/catalog");
            });
            assertThat(shortcuts.selectAccessibleOptions(userId, 1L, false, app.getId()))
                    .extracting(QuickLaunchItemVO::getMenuNumber).containsExactly("openapi_catalog");
            assertThat(menus.selectUserMenus(1L, 1L, app.getId(), true)).extracting(MenuEntity::getNumber)
                    .containsExactly("openapi_application", "openapi_catalog", "openapi_invocation");
            assertThat(jdbc.queryForObject("""
                    SELECT path FROM t_sys_openapi_release WHERE operation_key='sys.basicData.items.queryByCategory'
                    """, String.class)).isEqualTo("/openapi/sys/base/basic-data/v1/items/query");
        });
    }
}
