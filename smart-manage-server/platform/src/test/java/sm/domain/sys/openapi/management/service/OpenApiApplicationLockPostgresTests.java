package sm.domain.sys.openapi.management.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiApplicationLockPostgresTests {
    private static final long ID = -945920003L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(OpenApiApplicationMapper.class,
            OpenApiCredentialMapper.class);

    @AfterEach
    void cleanUp() {
        database.jdbc.update("DELETE FROM t_sys_openapi_credential WHERE application_id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_openapi_application WHERE id=?", ID);
    }

    @Test
    void materialPreparedBeforeAlgorithmChangeCannotBeCommitted() throws Exception {
        var session = database.session();
        var applications = session.getMapper(OpenApiApplicationMapper.class);
        var service = new OpenApiTxService(applications, session.getMapper(OpenApiCredentialMapper.class),
                null, null, null, null, null, null, null, null);
        database.jdbc.update("""
                INSERT INTO t_sys_openapi_application(id,number,name,proxy_user_id,proxy_org_id,encryption_algorithm,ip_ranges,description)
                VALUES (?,'verify-concurrent','并发测试',1,1,'NONE','127.0.0.1','旧描述')
                """, ID);
        database.verifyContention(() -> {
            var application = applications.selectForUpdate(ID);
            application.setEncryptionAlgorithm("SM4_GCM");
            application.setIpRanges(null);
            application.setDescription(null);
            assertEquals(1, applications.updateById(application));
        }, () -> assertThrows(BizException.class,
                () -> service.createCredential(ID, "verify", "凭据", null, "NONE", new byte[32], null, null)));
        assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_openapi_credential WHERE application_id=?", Integer.class, ID));
        assertEquals("SM4_GCM", database.jdbc.queryForObject("""
            SELECT encryption_algorithm FROM t_sys_openapi_application WHERE id=? AND ip_ranges IS NULL AND description IS NULL
            """, String.class, ID));
    }
}
