package sm.domain.sys.monitor.common.service;

import java.time.Instant;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 使用真实 PostgreSQL 驱动验证北京时间参数绑定和目录 UPSERT。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MonitorCatalogAccessorPostgresTests {
    private static final String INSTANCE_ID = "verify-monitor-instance";
    private static final String HOST_ID = "verify-monitor-host";

    @EnableTransactionManagement
    static class TransactionConfig {
    }

    @Test
    void lostLeaseRollsBackCatalogChangesMadeByLateHeartbeat() {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        var jdbc = new JdbcTemplate(source);
        String oldHost = "verify-monitor-displaced";
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(TransactionConfig.class, MonitorCatalogAccessor.class);
            context.registerBean(JdbcTemplate.class, () -> jdbc);
            context.registerBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(source));
            context.refresh();
            var accessor = context.getBean(MonitorCatalogAccessor.class);
            accessor.touch(instance(INSTANCE_ID, HOST_ID), () -> {
            });
            assertThrows(IllegalStateException.class, () -> accessor.touch(instance(INSTANCE_ID, oldHost), () -> {
                throw new IllegalStateException("已被新进程接管");
            }));
            assertEquals(HOST_ID, jdbc.queryForObject("SELECT host_id FROM t_sys_monitor_instance WHERE instance_id=?", String.class, INSTANCE_ID));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_monitor_host WHERE host_id=?", Integer.class, oldHost));
        } finally {
            jdbc.update("DELETE FROM t_sys_monitor_instance WHERE instance_id=?", INSTANCE_ID);
            jdbc.update("DELETE FROM t_sys_monitor_host WHERE host_id IN (?,?)", HOST_ID, oldHost);
        }
    }

    @Test
    void touchStoresUnzonedBeijingStartAndLastSeenTimes() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"),
                System.getProperty("smartManage.testDbPassword"));
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        MonitorCatalogAccessor accessor = new MonitorCatalogAccessor(jdbcTemplate);
        MonitorInstanceRegistry.RegisteredInstance instance = new MonitorInstanceRegistry.RegisteredInstance();
        instance.setInstanceId(INSTANCE_ID);
        instance.setHostId(HOST_ID);
        instance.setHostName("verify-host");
        instance.setOsName("Windows");
        instance.setOsVersion("test");
        instance.setArch("amd64");
        instance.setApplicationName("smart-manage");
        instance.setApplicationVersion("test");
        instance.setStartTime(Instant.parse("2026-12-31T15:59:59Z").toEpochMilli());
        instance.setLastSeenTime(Instant.parse("2026-12-31T16:00:00Z").toEpochMilli());

        try {
            accessor.touch(instance, () -> {
            });
            assertEquals(
                    LocalDateTime.parse("2026-12-31T23:59:59"),
                    jdbcTemplate.queryForObject(
                            "SELECT last_start_time FROM t_sys_monitor_instance WHERE instance_id=?",
                            LocalDateTime.class,
                            INSTANCE_ID));
            assertEquals(
                    LocalDateTime.parse("2027-01-01T00:00:00"),
                    jdbcTemplate.queryForObject(
                            "SELECT last_seen_time FROM t_sys_monitor_instance WHERE instance_id=?",
                            LocalDateTime.class,
                            INSTANCE_ID));
        } finally {
            jdbcTemplate.update("DELETE FROM t_sys_monitor_instance WHERE instance_id=?", INSTANCE_ID);
            jdbcTemplate.update("DELETE FROM t_sys_monitor_host WHERE host_id=?", HOST_ID);
        }
    }

    @Test
    void catalogsOneHostManyInstancesAndManyHostsAndReactivatesRetiredInstance() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"),
                System.getProperty("smartManage.testDbPassword"));
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        MonitorCatalogAccessor accessor = new MonitorCatalogAccessor(jdbc);
        String[] instanceIds = {"verify-monitor-a1", "verify-monitor-a2", "verify-monitor-b1"};
        try {
            accessor.touch(instance(instanceIds[0], "verify-host-a"), () -> {
            });
            accessor.touch(instance(instanceIds[1], "verify-host-a"), () -> {
            });
            accessor.touch(instance(instanceIds[2], "verify-host-b"), () -> {
            });
            assertEquals(
                    2,
                    jdbc.queryForObject(
                            "SELECT count(*) FROM t_sys_monitor_instance WHERE host_id='verify-host-a'",
                            Integer.class));
            assertEquals(
                    2,
                    jdbc.queryForObject(
                            "SELECT count(DISTINCT host_id) FROM t_sys_monitor_instance WHERE instance_id LIKE"
                                    + " 'verify-monitor-%'",
                            Integer.class));
            jdbc.update(
                    "UPDATE t_sys_monitor_instance SET lifecycle='RETIRED',retired_at=now() WHERE"
                            + " instance_id=?",
                    instanceIds[0]);
            accessor.touch(instance(instanceIds[0], "verify-host-a"), () -> {
            });
            assertEquals(
                    "ACTIVE",
                    jdbc.queryForObject(
                            "SELECT lifecycle FROM t_sys_monitor_instance WHERE instance_id=?",
                            String.class,
                            instanceIds[0]));
        } finally {
            for (String id : instanceIds) {
                jdbc.update("DELETE FROM t_sys_monitor_instance WHERE instance_id=?", id);
            }
            jdbc.update(
                    "DELETE FROM t_sys_monitor_host WHERE host_id IN ('verify-host-a','verify-host-b')");
        }
    }

    private MonitorInstanceRegistry.RegisteredInstance instance(String instanceId, String hostId) {
        MonitorInstanceRegistry.RegisteredInstance value = new MonitorInstanceRegistry.RegisteredInstance();
        value.setInstanceId(instanceId);
        value.setHostId(hostId);
        value.setHostName(hostId);
        value.setOsName("Windows");
        value.setOsVersion("test");
        value.setArch("amd64");
        value.setApplicationName("smart-manage");
        value.setApplicationVersion("test");
        value.setStartTime(System.currentTimeMillis() - 1000);
        value.setLastSeenTime(System.currentTimeMillis());
        return value;
    }
}
