package sm.domain.sys.base.user.quicklaunch.service;

import java.util.List;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.user.quicklaunch.mapper.UserHomeQuickLaunchMapper;
import sm.domain.sys.base.user.quicklaunch.model.enums.HomeScopeEnum;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class UserHomeQuickLaunchPostgresTests {
    private static final long USER_ID = -9461301L;

    @Test
    void waitingSaveRechecksRevokedRoleAndPreservesPreviousPreferences() throws Exception {
        var database = new PostgresWriteFixture(UserHomeQuickLaunchMapper.class);
        var mapper = database.session("mapper/sys/base/user/UserHomeQuickLaunchMapper.xml").getMapper(UserHomeQuickLaunchMapper.class);
        var service = new UserHomeQuickLaunchTxService(mapper);
        var jdbc = database.jdbc;
        database.transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password,enabled) VALUES (?,'verify-shortcuts','快速发起测试','verify-shortcuts','',true)", USER_ID);
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,is_primary,position) VALUES (-9461301,?,1,true,'测试')", USER_ID);
            jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (-9461301,'快速发起测试','verify-shortcuts')");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-9461301,?,1,-9461301)", USER_ID);
            jdbc.update("INSERT INTO t_sys_role_perms(id,role_id,permission_id) VALUES (-9461301,-9461301,10015),(-9461302,-9461301,10030)");
            jdbc.update("INSERT INTO t_sys_user_home_quick_launch(id,user_id,scope_type,menu_id,seq) VALUES (-9461301,?,'SYSTEM',2105,1)", USER_ID);
        });
        try {
            var option = mapper.selectAccessibleOptions(USER_ID, 1L, false, null).stream().filter(item -> item.getMenuId() == 2105L).findFirst().orElseThrow();
            assertEquals(jdbc.queryForObject("SELECT name FROM t_sys_domain WHERE id=?", String.class, option.getDomainId()), option.getDomainName());
            assertEquals(jdbc.queryForObject("SELECT parent_id FROM t_sys_menu WHERE id=?", Long.class, option.getMenuId()), option.getGroupId());
            // 模拟用户角色维护先取得用户行锁，在保存请求等待期间提交撤权。
            var failure = assertThrows(ExecutionException.class, () -> database.verifyContention(() -> {
                mapper.lockUser(USER_ID);
                jdbc.update("DELETE FROM t_sys_user_role WHERE user_id=?", USER_ID);
            }, () -> service.replace(USER_ID, 1L, false, HomeScopeEnum.SYSTEM, null, List.of(2105L))));
            assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertInstanceOf(BizException.class, failure.getCause()).getCode());
            assertEquals(-9461301L, jdbc.queryForObject("SELECT id FROM t_sys_user_home_quick_launch WHERE user_id=?", Long.class, USER_ID));
        } finally {
            database.transaction.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM t_sys_user_role WHERE user_id=?", USER_ID);
                jdbc.update("DELETE FROM t_sys_role_perms WHERE role_id=-9461301");
                jdbc.update("DELETE FROM t_sys_role WHERE id=-9461301");
                jdbc.update("DELETE FROM t_sys_user_assignment WHERE user_id=?", USER_ID);
                jdbc.update("DELETE FROM t_sys_user WHERE id=?", USER_ID);
            });
        }
    }
}
