package sm.domain.sys.base.sysparam.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.domain.sys.base.sysparam.model.form.SysParamSaveForm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SysParamPostgresTests {
    @Test
    void clearingFeatureMakesCustomParameterGlobal() throws Exception {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(SysParamMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(config);
        factory.setDataSource(source);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        factory.setPlugins(interceptor);
        var mapper = new SqlSessionTemplate(factory.getObject()).getMapper(SysParamMapper.class);
        var service = new SysParamTxService(mapper, mock(FeatureReferenceService.class), mock(OrgReferenceReader.class));
        new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(status -> {
            Long featureId = new JdbcTemplate(source).queryForObject("SELECT min(id) FROM t_sys_feature", Long.class);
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
