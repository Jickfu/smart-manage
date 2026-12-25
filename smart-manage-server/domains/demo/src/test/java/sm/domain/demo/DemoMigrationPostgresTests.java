package sm.domain.demo;

import java.util.UUID;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.infrastructure.persistence.FlywayMigrationConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 演示数据断言随 Demo 一起裁剪；只在验证脚本创建的临时数据库中执行。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class DemoMigrationPostgresTests {
    @Test
    void demoMigratesAndRestartsWithOnlyItsExpectedSeedData() throws Exception {
        String url = System.getProperty("smartManage.testDbUrl");
        String username = System.getProperty("smartManage.testDbUser");
        String password = System.getProperty("smartManage.testDbPassword");
        var verification = new JdbcTemplate(new DriverManagerDataSource(url, username, password));
        String currentDatabase = verification.queryForObject("SELECT current_database()", String.class);
        assertNotNull(currentDatabase);
        assertTrue(currentDatabase.startsWith("smart_manage_verify_"), "只允许从空库验证临时库创建测试库");
        String database = "smart_manage_demo_verify_" + UUID.randomUUID().toString().replace("-", "");
        String demoUrl = url.substring(0, url.lastIndexOf('/') + 1) + database;
        // 平台基线固定 public；必须独占数据库，避免其他领域的初始化数据影响专属断言。
        verification.execute("CREATE DATABASE " + database);
        try (var context = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            var source = new DriverManagerDataSource(demoUrl, username, password);
            var jdbc = new JdbcTemplate(source);
            var platform = Flyway.configure().dataSource(source)
                    .locations("classpath:db/platform/migration").cleanDisabled(true).validateMigrationNaming(true).load();
            var strategy = context.getBean(FlywayMigrationStrategy.class);
            strategy.migrate(platform);
            strategy.migrate(platform);
            assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM flyway_demo_schema_history WHERE version IN ('1','2','3') AND success", Integer.class));
            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM flyway_demo_schema_history WHERE version IN ('4','5') AND success", Integer.class));
            assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM t_sys_feature WHERE feature_key IN ('demo/office/leave','demo/office/travel','demo/office/expense')", Integer.class));
            assertEquals(7, jdbc.queryForObject("SELECT count(*) FROM t_sys_feature_data_object obj "
                    + "JOIN t_sys_feature feature ON feature.id = obj.feature_id WHERE feature.feature_key LIKE 'demo/office/%' "
                    + "AND to_regclass(obj.schema_name || '.' || obj.object_name) IS NOT NULL", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_demo_purchase_requisition", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_feature WHERE feature_key = 'demo/procurement'", Integer.class));
            assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM t_sys_org", Integer.class));
            assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM t_sys_org WHERE parent_id = 1 AND org_type = 'DEPARTMENT' AND number IN ('101','102','103')", Integer.class));
            assertEquals(Boolean.TRUE, jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM t_sys_feature WHERE feature_key LIKE 'demo/%')", Boolean.class));
            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM t_sys_feature_data_object data_object "
                    + "JOIN t_sys_feature feature ON feature.id = data_object.feature_id "
                    + "WHERE feature.feature_key = 'demo/procurement/purchase-requisition' "
                    + "AND to_regclass(data_object.schema_name || '.' || data_object.object_name) IS NOT NULL", Integer.class));
            verifyClearingOptionalFields(source, jdbc);
        } finally {
            verification.execute("DROP DATABASE " + database + " WITH (FORCE)");
        }
    }

    /** 复用已完成 demo 迁移的隔离库，验证采购主表更新语义。 */
    private void verifyClearingOptionalFields(DriverManagerDataSource source, JdbcTemplate jdbc) throws Exception {
        var configuration = new MybatisConfiguration();
        configuration.addMapper(PurchaseRequisitionMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        factory.setPlugins(plugins);
        factory.setConfiguration(configuration);
        factory.setDataSource(source);
        var mapper = new SqlSessionTemplate(factory.getObject()).getMapper(PurchaseRequisitionMapper.class);
        new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO t_demo_purchase_requisition(id,number,subject,org_id,applicant_id,biz_date,required_date,reason)
                    VALUES (-945920010,'test-clear','测试',1,1,current_date,current_date,'旧原因')
                    """);
            var document = mapper.selectById(-945920010L);
            document.setReason(null);
            document.setRequiredDate(null);
            assertEquals(1, mapper.updateById(document));
            var saved = mapper.selectById(document.getId());
            assertNull(saved.getReason());
            assertNull(saved.getRequiredDate());
        });
    }
}
