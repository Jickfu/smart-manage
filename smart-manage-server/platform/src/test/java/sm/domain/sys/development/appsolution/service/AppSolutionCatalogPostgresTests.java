package sm.domain.sys.development.appsolution.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class AppSolutionCatalogPostgresTests {
    @Test
    void applicationSolutionOwnsItsStorageAndOnlyOffersAdministratorOperations() {
        var jdbc = new PostgresWriteFixture().jdbc;
        var featureId = jdbc.queryForObject("SELECT id FROM t_sys_feature WHERE feature_key='sys/development/app-solution'", Long.class);
        assertThat(jdbc.queryForList("""
            SELECT object_name FROM t_sys_feature_data_object
            WHERE feature_id=? AND schema_name='public' AND to_regclass('public.' || object_name) IS NOT NULL
            ORDER BY seq
            """, String.class, featureId)).containsExactly("t_sys_app_solution", "t_sys_app_solution_release",
                "t_sys_app_solution_run", "t_sys_app_solution_install", "t_sys_app_solution_member", "t_sys_app_solution_candidate",
                "t_sys_app_solution_directory", "t_sys_app_solution_directory_snapshot");
        assertThat(jdbc.queryForList("SELECT administrator_only FROM t_sys_permission WHERE feature_id=?", Boolean.class, featureId))
                .hasSize(17).containsOnly(true);
    }
}
