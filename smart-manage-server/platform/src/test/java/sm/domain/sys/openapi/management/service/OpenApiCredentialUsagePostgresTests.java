package sm.domain.sys.openapi.management.service;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 用真实 Mapper 验证最近使用不倒退、不推进编辑版本，也不被凭据启停快照覆盖。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiCredentialUsagePostgresTests {
    private static final long APPLICATION_ID = 9260120201L;
    private static final long CREDENTIAL_ID = 9260120202L;
    private static final String KEY_ID = "sm_verify_credential_usage";
    private JdbcTemplate jdbc;
    private OpenApiCredentialMapper mapper;

    @BeforeEach
    void setUp() throws Exception {
        String url = System.getProperty("smartManage.testDbUrl");
        assertTrue(url != null && url.contains("/smart_manage_verify_"), "只能使用空库验证脚本创建的临时数据库");
        var source = new DriverManagerDataSource(url,
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(OpenApiCredentialMapper.class);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(configuration);
        factory.setPlugins(interceptor);
        mapper = new SqlSessionTemplate(factory.getObject()).getMapper(OpenApiCredentialMapper.class);
        jdbc.update("""
                INSERT INTO t_sys_openapi_application(id, number, name, proxy_user_id, proxy_org_id, encryption_algorithm)
                SELECT ?, 'verify-credential-usage', '凭据使用时间验证',
                    (SELECT min(id) FROM t_sys_user), (SELECT min(id) FROM t_sys_org), 'NONE'
                """, APPLICATION_ID);
        jdbc.update("""
                INSERT INTO t_sys_openapi_credential(id, application_id, key_id, name, encryption_algorithm, signing_secret_cipher, version)
                VALUES (?, ?, ?, '凭据使用时间验证', 'NONE', 'fixture-ciphertext', 7)
                """, CREDENTIAL_ID, APPLICATION_ID, KEY_ID);
    }

    @AfterEach
    void cleanUp() {
        if (jdbc != null) {
            jdbc.update("DELETE FROM t_sys_openapi_credential WHERE id = ?", CREDENTIAL_ID);
            jdbc.update("DELETE FROM t_sys_openapi_application WHERE id = ?", APPLICATION_ID);
        }
    }

    @Test
    void usageAdvancesMonotonicallyWithoutEditingCredentialVersion() {
        LocalDateTime firstUse = LocalDateTime.of(2026, 12, 2, 9, 0);
        LocalDateTime latestUse = firstUse.plusMinutes(1);
        assertEquals(1, mapper.updateLastUsedAt(KEY_ID, firstUse));
        assertEquals(1, mapper.updateLastUsedAt(KEY_ID, latestUse));
        assertEquals(0, mapper.updateLastUsedAt(KEY_ID, firstUse));
        assertEquals(0, mapper.updateLastUsedAt("unknown-key", latestUse));

        var credential = mapper.selectById(CREDENTIAL_ID);
        assertEquals(latestUse, credential.getLastUsedAt());
        assertEquals(7, credential.getVersion());
    }

    @Test
    void staleEnableSnapshotCannotOverwriteNewUsageTime() {
        LocalDateTime firstUse = LocalDateTime.of(2026, 12, 2, 9, 0);
        LocalDateTime latestUse = firstUse.plusMinutes(1);
        mapper.updateLastUsedAt(KEY_ID, firstUse);
        var staleCredential = mapper.selectById(CREDENTIAL_ID);
        mapper.updateLastUsedAt(KEY_ID, latestUse);

        staleCredential.setEnabled(false);
        assertEquals(1, mapper.updateById(staleCredential));
        var credential = mapper.selectById(CREDENTIAL_ID);
        assertEquals(latestUse, credential.getLastUsedAt());
        assertEquals(8, credential.getVersion());
        assertEquals(Boolean.FALSE, credential.getEnabled());
    }
}
