package sm.domain.sys.base.sysparam.service;

import java.util.Map;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.sysparam.contract.SystemParameterReader;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.domain.sys.base.sysparam.model.form.SysParamSaveForm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SysParamPostgresTests {
    private SysParamMapper mapper;
    private SysParamTxService service;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;

    @BeforeEach
    void setUp() throws Exception {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(SysParamMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(config);
        factory.setDataSource(source);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        factory.setPlugins(interceptor);
        mapper = new SqlSessionTemplate(factory.getObject()).getMapper(SysParamMapper.class);
        service = new SysParamTxService(mapper, mock(FeatureReferenceService.class), mock(OrgReferenceReader.class));
    }

    @Test
    void currentValueBypassesSharedAndSessionCaches() {
        var cache = mock(SysParamCacheAccessor.class);
        when(cache.getAll()).thenReturn(Map.of("VERIFY_CURRENT", "cached"));
        SystemParameterReader reader = new SysParamService(mapper, service, mock(RegistrationPolicyAdminService.class),
                cache, mock(FeatureReferenceService.class));
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO t_sys_param(id, number, name, value) VALUES (-1, 'VERIFY_CURRENT', '开关', 'on')");
            assertEquals("cached", reader.getString("VERIFY_CURRENT"));
            assertEquals("on", reader.getCurrentValue("VERIFY_CURRENT"));
            // 同一事务内绕过 Mapper 更新，确认第二次读取不会复用第一次查询的结果。
            jdbc.update("UPDATE t_sys_param SET value = 'off' WHERE number = 'VERIFY_CURRENT'");
            assertEquals("off", reader.getCurrentValue("VERIFY_CURRENT"));
            assertNull(reader.getCurrentValue("VERIFY_MISSING"));
            status.setRollbackOnly();
        });
    }

    @Test
    void clearingFeatureMakesCustomParameterGlobal() {
        transaction.executeWithoutResult(status -> {
            Long featureId = jdbc.queryForObject("SELECT min(id) FROM t_sys_feature", Long.class);
            var form = new SysParamSaveForm();
            form.setNumber("VERIFY_SCOPE");
            form.setName("范围验证");
            form.setFeatureId(featureId);
            Long id = service.save(form);
            var saved = mapper.selectById(id);
            assertEquals(featureId, saved.getFeatureId());
            form.setId(id);
            form.setVersion(saved.getVersion());
            form.setFeatureId(null);
            service.save(form);
            assertNull(mapper.selectById(id).getFeatureId());
            status.setRollbackOnly();
        });
    }
}
