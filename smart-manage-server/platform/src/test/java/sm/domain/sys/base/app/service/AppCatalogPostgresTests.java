package sm.domain.sys.base.app.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.model.vo.DomainAppsVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class AppCatalogPostgresTests {
    @Test
    void administratorCanOpenExactlyTheEnabledAppsAndStillManageTheFullCatalog() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml").getMapper(AppMapper.class);
        var currentUser = mock(CurrentUserContext.class);
        when(currentUser.isAdministrator()).thenReturn(true);
        var service = new AppService(currentUser, mapper, new AppTxService(mapper));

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
