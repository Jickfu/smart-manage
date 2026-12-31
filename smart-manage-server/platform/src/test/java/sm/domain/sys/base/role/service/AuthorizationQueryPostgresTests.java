package sm.domain.sys.base.role.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.role.mapper.AuthorizationQueryMapper;
import sm.domain.sys.base.role.model.form.RoleMemberForm;
import sm.domain.sys.base.role.model.form.UserEffectivePermissionForm;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceRegistry;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class AuthorizationQueryPostgresTests {
    @Test
    void manualAndInheritedSourcesOverlapWithoutDuplicatingTheEffectiveGrant() throws Exception {
        var database = new PostgresWriteFixture(AuthorizationQueryMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/role/AuthorizationQueryMapper.xml")
                .getMapper(AuthorizationQueryMapper.class);
        var service = new AuthorizationQueryService(mapper, mock(BusinessResourceRegistry.class));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var jdbc = database.jdbc;
            jdbc.update("INSERT INTO t_sys_org(id, name, number, number_path, name_path) VALUES (-7511,'第一部门','first','first','第一部门'),(-7512,'第二部门','second','second','第二部门')");
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (-7513,'role_query','核对样例','role_query','')");
            jdbc.update("INSERT INTO t_sys_user_assignment(id, user_id, org_id, position, is_primary) VALUES (-7514,-7513,-7511,'主职',true),(-7515,-7513,-7512,'兼职',false)");
            jdbc.update("INSERT INTO t_sys_role(id, name, number) VALUES (-7516,'基础浏览','base_viewer')");
            jdbc.update("UPDATE t_sys_role_default SET role_id=-7516 WHERE id=1");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (-7517,-7513,-7512,-7516)");
            jdbc.update("INSERT INTO t_sys_role_perms(id,role_id,permission_id) VALUES (-7518,-7516,10012),(-7519,-7516,510000000000000001)");
            jdbc.update("INSERT INTO t_sys_role_data_scope(id,role_id,resource_type,scope_type) VALUES (-7520,-7516,'DEMO','CUSTOM_ORGS')");
            jdbc.update("INSERT INTO t_sys_role_data_scope_org(id,scope_rule_id,org_id) VALUES (-7521,-7520,-7511)");

            var form = new UserEffectivePermissionForm();
            form.setUserId(-7513L);
            assertEquals(-7511L, service.effectivePermissions(form).getOrgId());
            form.setOrgId(-7512L);
            var snapshot = service.effectivePermissions(form);
            var source = snapshot.getRoles().getFirst();
            assertTrue(source.getManual() && source.getInherited() && source.getEffective());
            assertEquals(1, snapshot.getPermissions().size());
            assertEquals("sys:base:user:listPage", snapshot.getPermissions().getFirst().getNumber());
            assertEquals("第一部门", snapshot.getScopes().getFirst().getOrgNames());

            var members = new RoleMemberForm();
            members.setRoleId(-7516L);
            members.setKeyword("role_");
            var result = service.members(members);
            assertEquals(1L, result.getManualCount());
            assertEquals(1L, result.getInheritedCount());
            assertEquals(2, result.getPage().getRecords().size());
            members.setSource(RoleMemberForm.Source.MANUAL);
            assertEquals(1, service.members(members).getPage().getRecords().size());
            members.setKeyword("%");
            assertTrue(service.members(members).getPage().getRecords().isEmpty());
            var usage = service.usage(10012L);
            assertEquals("基础浏览", usage.getRoles().getFirst().getName());
            assertTrue(usage.getMenus().stream().anyMatch(menu -> "user".equals(menu.getNumber())));
            assertTrue(service.usage(510000000000000001L).getAdministratorOnly());
            jdbc.update("UPDATE t_sys_org SET enabled=false WHERE id=-7512");
            var inactive = service.effectivePermissions(form);
            assertTrue(inactive.getPermissions().isEmpty());
            assertFalse(inactive.getRoles().getFirst().getEffective());
            members.setKeyword(null);
            members.setSource(RoleMemberForm.Source.INHERITED);
            assertEquals(1, service.members(members).getPage().getRecords().size());
            form.setOrgId(-7999L);
            assertThrows(BizException.class, () -> service.effectivePermissions(form));
            form.setOrgId(null);
            form.setUserId(1L);
            assertTrue(service.effectivePermissions(form).getAdministrator());
        });
    }
}
