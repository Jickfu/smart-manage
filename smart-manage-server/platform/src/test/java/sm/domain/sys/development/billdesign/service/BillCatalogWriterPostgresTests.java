package sm.domain.sys.development.billdesign.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillCatalogWriterPostgresTests {
    @Test
    void onlyDirectoryNumbersThatCanBuildObjectKeysAreOffered() {
        var database = new PostgresWriteFixture();
        var catalog = new BillCatalogWriter(database.jdbc);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("INSERT INTO t_sys_domain(id,number,name) VALUES (-9461207,'ERP-1','不兼容领域')");
            database.jdbc.update("""
                    INSERT INTO t_sys_app(id,domain_id,number,name,icon)
                    VALUES (-9461208,-9461207,'verify_domain','不兼容领域应用','app'),
                           (-9461209,4,'verify-app','不兼容应用','app')
                    """);
            var apps = catalog.apps();
            assertTrue(apps.stream().anyMatch(item -> "sys".equals(item.domain()) && "base".equals(item.app())));
            assertFalse(apps.stream().anyMatch(item -> "verify_domain".equals(item.app()) || "verify-app".equals(item.app())));
        });
    }

    @Test
    void applicationEditsWaitUntilInitialDesignWriteEnds() throws Exception {
        var database = new PostgresWriteFixture(AppMapper.class);
        var mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/app/AppMapper.xml").getMapper(AppMapper.class);
        var catalog = new BillCatalogWriter(database.jdbc);
        database.verifyContention(
                () -> assertEquals(31L, catalog.application("sys.base.travel")),
                () -> assertEquals("base", mapper.selectForUpdate(31L).getNumber()));
    }
}
