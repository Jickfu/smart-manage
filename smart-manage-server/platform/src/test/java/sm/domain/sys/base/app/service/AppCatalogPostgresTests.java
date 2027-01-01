package sm.domain.sys.base.app.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.model.vo.DomainAppsVO;
import sm.domain.sys.development.common.ApplicationUseCheck;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class AppCatalogPostgresTests {
    @Test
    void normalApplicationSwitchesAreCheckedAgainstTheFinalBatchAndKeepTheirExistingLifecycle() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml").getMapper(AppMapper.class);
        var useCheck = mock(ApplicationUseCheck.class);
        var currentUser = mock(CurrentUserContext.class);
        when(currentUser.getUserId()).thenReturn(1L);
        var tx = new AppTxService(mapper, new AppWriter(mapper, useCheck, currentUser), mock(AppDevelopmentService.class));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("INSERT INTO t_sys_domain(id,number,name) VALUES (-9461251,'verifybatch','批量启停')");
            database.jdbc.update("""
                    INSERT INTO t_sys_app(id,domain_id,number,name,icon) VALUES
                    (-9461252,-9461251,'verify_first','第一应用','app'),(-9461253,-9461251,'verify_second','第二应用','app')
                    """);
            doAnswer(invocation -> {
                assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_app WHERE domain_id=-9461251 AND enabled", Integer.class));
                return null;
            }).when(useCheck).verify("verifybatch.verify_second", false);
            var ids = List.of(-9461252L, -9461253L, -9461253L);
            tx.updateEnabled(ids, false);
            verify(useCheck).verify("verifybatch.verify_first", false);
            verify(useCheck).verify("verifybatch.verify_second", false);
            tx.updateEnabled(ids, true);
            verify(useCheck).verify("verifybatch.verify_first", true);
            verify(useCheck).verify("verifybatch.verify_second", true);
            assertEquals(2, mapper.selectById(-9461252L).getVersion());
            assertFalse(mapper.anyManaged(ids));
        });
    }

    @Test
    void aDraftAlreadyReservesItsApplicationAndDomainButAllowsRenaming() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml").getMapper(AppMapper.class);
        var service = new AppTxService(mapper, new AppWriter(mapper, mock(sm.domain.sys.development.common.ApplicationUseCheck.class), mock(sm.system.security.context.CurrentUserContext.class)), mock(AppDevelopmentService.class));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("INSERT INTO t_sys_domain(id,number,name) VALUES (-9461203,'verifyowner','原领域'),(-9461204,'verifytarget','目标领域')");
            database.jdbc.update("INSERT INTO t_sys_app(id,domain_id,number,name,icon) VALUES (-9461205,-9461203,'verify_app','原应用','app')");
            database.jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                    VALUES (-9461206,'verifyowner.verify_app.travel','申请单','{}',1,1)
                    """);
            assertFalse(mapper.hasPageDesign("verifyxapp"));
            var form = new AppSaveForm();
            form.setId(-9461205L);
            form.setNumber("verify_app");
            form.setName("更新名称");
            form.setVersion(0);
            form.setDomainId(-9461204L);
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.deleteById(form.getId())).getCode());
            database.jdbc.update("DELETE FROM t_sys_bill_design WHERE id=-9461206");
            database.jdbc.update("""
                    INSERT INTO t_sys_report(id,report_key,name,source_key,source_version,draft,version,create_user,update_user)
                    VALUES (-9461206,'verifyowner.verify_app.summary','统计表','verifyowner.verify_app.travel',1,'{}',1,1,1)
                    """);
            assertFalse(mapper.hasPageDesign("verifyxapp"));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.deleteById(form.getId())).getCode());
            database.jdbc.update("DELETE FROM t_sys_report WHERE id=-9461206");
            database.jdbc.update("INSERT INTO t_sys_app_home(application,draft,version,create_user,update_user) VALUES ('verifyowner.verify_app','{}',1,1,1)");
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.deleteById(form.getId())).getCode());
            database.jdbc.update("DELETE FROM t_sys_app_home WHERE application='verifyowner.verify_app'");
            // 即使设计已删除，空分组仍然是当前应用的本地配置。
            database.jdbc.update("""
                    INSERT INTO t_sys_workspace_group(id,app_id,number,name,seq,create_user,update_user)
                    VALUES (-9461207,-9461205,'demo','示例',10,1,1)
                    """);
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.deleteById(form.getId())).getCode());
            form.setDomainId(-9461203L);
            assertEquals(form.getId(), service.save(form));
            assertEquals("更新名称", mapper.selectById(form.getId()).getName());
        });
    }

    @Test
    void administratorCanOpenExactlyTheEnabledAppsAndStillManageTheFullCatalog() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml").getMapper(AppMapper.class);
        var currentUser = mock(CurrentUserContext.class);
        when(currentUser.isAdministrator()).thenReturn(true);
        var service = new AppService(currentUser, mapper, new AppTxService(mapper, new AppWriter(mapper, mock(sm.domain.sys.development.common.ApplicationUseCheck.class), mock(sm.system.security.context.CurrentUserContext.class)), mock(AppDevelopmentService.class)));

        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("INSERT INTO t_sys_domain(id,number,name) VALUES (-9461201,'verifycatalog','测试领域')");
            assertTrue(service.getAllDomainApps().stream().anyMatch(domain -> domain.getId() == -9461201L && domain.getAppList().isEmpty()));
            // 管理员无需菜单授权，停用应用或领域后同一会话中的入口和按编码查询均须立即失效。
            database.jdbc.update("INSERT INTO t_sys_app(id,domain_id,number,name,icon) VALUES (-9461202,-9461201,'verifyentry','测试应用','app')");
            assertEquals("verifycatalog", entry(service.getUserDomainApps(1L)).getDomainNumber());
            assertEquals(-9461202L, service.getUserAppByNumber(1L, "verifyentry").getId());
            service.disable(List.of(-9461202L));
            assertUnavailable(service);
            service.enable(List.of(-9461202L));
            assertEquals(-9461202L, entry(service.getUserDomainApps(1L)).getId());
            database.jdbc.update("UPDATE t_sys_domain SET enabled=false WHERE id=-9461201");
            assertUnavailable(service);
        });
    }

    private void assertUnavailable(AppService service) {
        assertFalse(service.getUserDomainApps(1L).stream().anyMatch(domain -> domain.getId() == -9461201L));
        var error = assertThrows(BizException.class, () -> service.getUserAppByNumber(1L, "verifyentry"));
        assertEquals(ResultEnum.NOT_FOUND.getCode(), error.getCode());
        assertEquals(-9461202L, entry(service.getAllDomainApps()).getId());
    }

    private AppVO entry(List<DomainAppsVO> domains) {
        return domains.stream().filter(domain -> domain.getId() == -9461201L).findFirst().orElseThrow().getAppList().getFirst();
    }
}
