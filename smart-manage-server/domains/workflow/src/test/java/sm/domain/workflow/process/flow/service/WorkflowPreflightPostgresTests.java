package sm.domain.workflow.process.flow.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.workflow.process.flow.constant.FlowPermission;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 独立 schema 复现旧历史与不完整安装，平台迁移入口用断点替身，不写入真实平台表。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class WorkflowPreflightPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private String schema;
    private FlywayMigrationStrategy strategy;

    @BeforeEach
    void createSchema() {
        assertThat(database.jdbc.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        String target = "workflow_check_" + UUID.randomUUID().toString().replace("-", "");
        database.jdbc.execute("CREATE SCHEMA " + target);
        schema = target;
        try (var context = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            strategy = context.getBean(FlywayMigrationStrategy.class);
        }
    }

    @AfterEach
    void removeSchema() {
        if (schema != null) {
            database.jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void oldHistoryAloneStopsBeforePlatformWrites(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("V1__warm_flow_schema.sql"), "SELECT 1;");
        Flyway.configure().dataSource(database.jdbc.getDataSource()).defaultSchema(schema)
                .table("flyway_workflow_schema_history")
                .locations("filesystem:" + directory.toAbsolutePath().toString().replace('\\', '/')).load().migrate();
        String history = "SELECT * FROM " + schema + ".flyway_workflow_schema_history ORDER BY installed_rank";
        var before = database.jdbc.queryForList(history);
        assertBlocked("Warm-Flow");
        assertThat(database.jdbc.queryForList(history)).isEqualTo(before);
    }

    @Test
    void orphanEngineAndSharedBusinessTablesStopBeforeBaselining() {
        database.jdbc.execute("CREATE TABLE " + schema + ".flow_instance(id bigint)");
        assertBlocked("flow_instance");
        database.jdbc.execute("ALTER TABLE " + schema + ".flow_instance RENAME TO t_workflow_instance");
        assertBlocked("t_workflow_instance");
        database.jdbc.execute("ALTER TABLE " + schema + ".t_workflow_instance RENAME TO t_workflow_binding_history");
        assertBlocked("t_workflow_binding_history");
        assertThat(database.jdbc.queryForObject("SELECT to_regclass(?)::text", String.class, schema + ".flyway_workflow_schema_history")).isNull();
    }

    @Test
    void abandonedCatalogCannotBeOverwritten() {
        database.jdbc.execute("CREATE TABLE " + schema + ".t_sys_domain(number text)");
        database.jdbc.execute("INSERT INTO " + schema + ".t_sys_domain VALUES ('workflow')");
        assertBlocked("领域目录");
    }

    @Test
    void currentSchemaCanRestartAndIgnoresOtherSchemas() {
        var other = schema + "_other";
        database.jdbc.execute("CREATE SCHEMA " + other);
        try {
            database.jdbc.execute("CREATE TABLE " + other + ".flow_instance(id bigint)");
            assertReady();
            Flyway.configure().dataSource(database.jdbc.getDataSource()).defaultSchema(schema)
                    .table("flyway_workflow_schema_history").locations("classpath:db/workflow/migration")
                    .target("1").load().migrate();
            assertReady();
            assertReady();
        } finally {
            database.jdbc.execute("DROP SCHEMA " + other + " CASCADE");
        }
    }

    @Test
    void baselineIncludesAuditAuthorizationAndIndependentNoticePermissions() {
        // 只复制目录结构，验证空库安装、V1 后继续启动及再次迁移，不依赖其他领域的种子数据。
        for (String table : List.of("t_sys_domain", "t_sys_app", "t_sys_feature", "t_sys_permission", "t_sys_menu", "t_sys_feature_data_object", "t_sys_role_perms")) {
            database.jdbc.execute("CREATE TABLE " + schema + "." + table + " (LIKE public." + table + " INCLUDING ALL)");
        }
        var migration = Flyway.configure().dataSource(database.jdbc.getDataSource()).defaultSchema(schema)
                .table("flyway_workflow_schema_history").locations("classpath:db/workflow/migration")
                .baselineOnMigrate(true).baselineVersion("0");
        assertThat(migration.target("1").load().migrate().migrationsExecuted).isOne();
        assertThat(columns("t_workflow_design")).contains("create_user", "create_time", "update_user", "update_time").doesNotContain("creator_id");
        assertThat(columns("t_workflow_binding")).contains("create_user", "create_time", "update_user", "update_time");
        assertThat(columns("t_workflow_binding_history")).contains("binding_id", "revision", "operation", "actor_id", "change_time", "condition");
        assertThat(columns("t_workflow_release")).contains("automation_authorized", "authorization_user_id", "authorization_time", "authorization_reason");
        assertThat(columns("t_workflow_event")).contains("instance_id", "business_type", "business_id", "number", "org_id");
        assertThat(columns("t_workflow_notice")).contains("instance_id", "business_type", "business_id", "number", "org_id");
        assertReady();

        var latest = migration.target("latest").load();
        assertThat(latest.migrate().migrationsExecuted).isOne();
        assertThat(database.jdbc.queryForObject("""
                SELECT a.feature_key FROM %1$s.t_sys_feature a JOIN %1$s.t_sys_feature_data_object b ON b.feature_id = a.id
                 WHERE b.object_name = 't_workflow_binding_history' AND b.object_role = 'DETAIL'
                """.formatted(schema), String.class)).isEqualTo("workflow/process/management");
        assertThat(database.jdbc.queryForList("SELECT version FROM " + schema + ".flyway_workflow_schema_history WHERE success ORDER BY installed_rank", String.class))
                .containsExactly("0", "1", "2");
        assertThat(permissions("workflow_task_monitor", "workflow/process/task-monitor", "t_workflow_task"))
                .containsExactlyInAnyOrder("workflow:process:task-monitor", FlowPermission.TASK_MONITOR_LIST_PAGE, FlowPermission.TASK_MONITOR_REASSIGN);
        assertThat(permissions("workflow_notice", "workflow/process/notice", "t_workflow_notice"))
                .containsExactlyInAnyOrder("workflow:process:notice", FlowPermission.NOTICE_LIST_PAGE, FlowPermission.NOTICE_RETRY);
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM " + schema + ".t_sys_role_perms", Long.class)).isZero();

        // 管理员仅授予任务监控查询时，后续启动不能扩大为投递查询或重试权限。
        database.jdbc.update("INSERT INTO " + schema + ".t_sys_role_perms (id, role_id, permission_id) SELECT 1, 10, id FROM " + schema + ".t_sys_permission WHERE number = ?", FlowPermission.TASK_MONITOR_LIST_PAGE);
        assertReady();
        assertThat(latest.migrate().migrationsExecuted).isZero();
        assertThat(database.jdbc.queryForList("SELECT permission.number FROM " + schema + ".t_sys_role_perms grants JOIN " + schema + ".t_sys_permission permission ON permission.id = grants.permission_id WHERE grants.role_id = 10", String.class))
                .containsExactly(FlowPermission.TASK_MONITOR_LIST_PAGE);
    }

    private List<String> columns(String table) {
        return database.jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema = ? AND table_name = ?", String.class, schema, table);
    }

    private List<String> permissions(String menuNumber, String featureKey, String primaryObject) {
        return database.jdbc.queryForList("""
                SELECT permission.number
                  FROM %1$s.t_sys_menu menu
                  JOIN %1$s.t_sys_feature feature ON feature.id = menu.feature_id
                  JOIN %1$s.t_sys_permission entry ON entry.id = menu.permission_id AND entry.feature_id = feature.id
                  JOIN %1$s.t_sys_permission permission ON permission.feature_id = feature.id
                  JOIN %1$s.t_sys_feature_data_object data_object ON data_object.feature_id = feature.id
                 WHERE menu.number = ? AND menu.enabled AND menu.component = feature.feature_key AND feature.feature_key = ?
                   AND entry.number = replace(feature.feature_key, '/', ':')
                   AND data_object.object_name = ? AND data_object.object_role = 'PRIMARY'
                """.formatted(schema), String.class, menuNumber, featureKey, primaryObject);
    }

    private Flyway platform() {
        var platform = mock(Flyway.class);
        when(platform.getConfiguration()).thenReturn(Flyway.configure().dataSource(database.jdbc.getDataSource()).defaultSchema(schema));
        when(platform.migrate()).thenThrow(new PlatformReached());
        return platform;
    }

    private void assertBlocked(String expected) {
        var platform = platform();
        var failure = assertThrows(IllegalStateException.class, () -> strategy.migrate(platform));
        assertThat(failure.getCause()).isInstanceOf(SQLException.class).hasMessageContaining(expected);
        verify(platform, never()).migrate();
    }

    private void assertReady() {
        var platform = platform();
        assertThrows(PlatformReached.class, () -> strategy.migrate(platform));
        verify(platform).migrate();
    }

    private static final class PlatformReached extends RuntimeException {
    }
}
