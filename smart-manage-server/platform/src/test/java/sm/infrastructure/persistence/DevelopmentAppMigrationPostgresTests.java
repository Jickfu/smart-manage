package sm.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 验证开发平台升级保留既有资源、入口自定义和访问限制。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class DevelopmentAppMigrationPostgresTests {
    @ParameterizedTest
    @CsvSource({"4,true,true", "4,false,true", "-10,true,true", "-10,false,false"})
    void movesDesignerWithoutExposingRestrictedShortcuts(long oldDomainId, boolean domainEnabled, boolean keepEnabled) {
        verifyUpgrade(source -> {
            var migration = Flyway.configure().dataSource(source).locations("classpath:db/platform/migration").cleanDisabled(true);
            migration.target("3").load().migrate();
            var jdbc = new JdbcTemplate(source);
            jdbc.update("INSERT INTO t_sys_domain(id,name,number) VALUES (-10,'其他领域','other')");
            jdbc.update("UPDATE t_sys_app SET domain_id=? WHERE id=31", oldDomainId);
            jdbc.update("UPDATE t_sys_domain SET enabled=? WHERE id=?", domainEnabled, oldDomainId);
            prepareEntries(jdbc);
            var upgrade = migration.target("4").load();
            assertThat(upgrade.migrate().migrationsExecuted).isOne();
            assertThat(upgrade.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_feature
                    WHERE id=570000000000000100 AND feature_key='sys/development/bill-design'
                      AND custom_name='自定义设计' AND custom_seq=88
                    """, Integer.class)).isOne();
            assertThat(jdbc.queryForList("""
                    SELECT menu.number FROM t_sys_menu menu JOIN t_sys_app app ON app.id=menu.app_id
                    WHERE app.number='development' AND menu.parent_id=0
                    """, String.class)).containsExactlyInAnyOrder("bill_design", "custom_root", "custom_link", "disabled_group_link");
            assertThat(jdbc.queryForList("""
                    SELECT number FROM t_sys_menu WHERE feature_id=570000000000000100 AND enabled
                    """, String.class)).containsExactlyInAnyOrderElementsOf(keepEnabled ? List.of("bill_design", "custom_root") : List.of());
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_user_home_quick_launch shortcut JOIN t_sys_menu menu ON menu.id=shortcut.menu_id
                    WHERE menu.id=570000000000000110 AND menu.name='我的设计器'
                      AND ((shortcut.scope_type='APPLICATION' AND shortcut.app_id=menu.app_id AND shortcut.seq=9)
                        OR (shortcut.scope_type='SYSTEM' AND shortcut.app_id IS NULL AND shortcut.seq=17))
                    """, Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT app_id FROM t_sys_user_home_quick_launch WHERE id=-105", Long.class)).isEqualTo(32L);
        });
    }

    @Test
    void addingWorkspacePreservesDesignsAndCustomizedToolsWithoutGroupingExistingResources() {
        verifyUpgrade(source -> {
            var migration = Flyway.configure().dataSource(source).locations("classpath:db/platform/migration").cleanDisabled(true);
            migration.target("13").load().migrate();
            var jdbc = new JdbcTemplate(source);
            jdbc.update("UPDATE t_sys_menu SET name='单据工具',enabled=false WHERE number='bill_design'");
            // 同前缀的自定义权限和其他应用同名入口都不占用本次新增的标识。
            jdbc.update("""
                    INSERT INTO t_sys_permission(id,name,number,source,app_id)
                    VALUES (-116,'扩展分组','sys:development:app-workspace:extra','CUSTOM',31)
                    """);
            jdbc.update("""
                    INSERT INTO t_sys_menu(id,number,name,level,app_id,permission_id)
                    VALUES (-117,'app_workspace','其他应用的分组',0,31,-116)
                    """);
            jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                    VALUES (-9462371,'demo.office.travel','出差申请','{}',1,1),
                           (-9462372,'demo.office.app_workspace','其他应用的草稿','{}',1,1)
                    """);
            var before = jdbc.queryForMap("SELECT * FROM t_sys_bill_design WHERE id=-9462371");
            var menu = jdbc.queryForMap("SELECT * FROM t_sys_menu WHERE number='bill_design'");
            var upgrade = migration.target("14").load();
            assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(jdbc.queryForMap("SELECT * FROM t_sys_bill_design WHERE id=-9462371")).isEqualTo(before);
            assertThat(jdbc.queryForMap("SELECT * FROM t_sys_menu WHERE number='bill_design'")).isEqualTo(menu);
            assertThat(jdbc.queryForObject("SELECT name FROM t_sys_menu WHERE id=-117", String.class)).isEqualTo("其他应用的分组");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_workspace_member", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_workspace_group", Integer.class)).isZero();
            assertThat(upgrade.migrate().migrationsExecuted).isZero();
        });
    }

    @Test
    void reportsWorkspaceConflictsBeforeChangingAnyExistingResource() {
        verifyUpgrade(source -> {
            var migration = Flyway.configure().dataSource(source).locations("classpath:db/platform/migration").cleanDisabled(true);
            migration.target("13").load().migrate();
            var jdbc = new JdbcTemplate(source);
            jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,create_user,update_user)
                    VALUES (-121,'sys.development.app_workspace','自定义单据','{}',1,1)
                    """);
            var upgrade = migration.target("14").load();
            // 仅有草稿时，原有约束不会报错，但若新菜单占用编码，原单据将永远无法首次发布。
            assertThatThrownBy(upgrade::migrate).isInstanceOf(FlywayException.class).rootCause()
                    .hasMessageContaining("单据设计 sys.development.app_workspace");
            jdbc.update("""
                    INSERT INTO t_sys_feature(id,feature_key,app_id,default_name,source)
                    VALUES (-122,'sys/development/app-workspace',570000000000001000,'自定义功能','EXTERNAL')
                    """);
            jdbc.update("""
                    INSERT INTO t_sys_permission(id,name,number,source,app_id)
                    VALUES (-123,'自定义权限','sys:development:app-workspace:move','CUSTOM',570000000000001000)
                    """);
            jdbc.update("""
                    INSERT INTO t_sys_menu(id,number,name,level,app_id,permission_id,enabled)
                    VALUES (-124,'app_workspace','停用分组',0,570000000000001000,-123,false)
                    """);
            assertThatThrownBy(upgrade::migrate).isInstanceOf(FlywayException.class).rootCause()
                    .hasMessageContaining("单据设计 sys.development.app_workspace")
                    .hasMessageContaining("功能 sys/development/app-workspace")
                    .hasMessageContaining("权限 sys:development:app-workspace:move")
                    .hasMessageContaining("开发平台菜单 app_workspace");
            assertThat(jdbc.queryForObject("SELECT to_regclass('public.t_sys_workspace_group') IS NULL", Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT name FROM t_sys_bill_design WHERE id=-121", String.class)).isEqualTo("自定义单据");
            assertThat(jdbc.queryForObject("SELECT enabled FROM t_sys_menu WHERE id=-124", Boolean.class)).isFalse();
            assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("13");
        });
    }

    private void verifyUpgrade(Consumer<DriverManagerDataSource> verificationCase) {
        String url = System.getProperty("smartManage.testDbUrl");
        String username = System.getProperty("smartManage.testDbUser");
        String password = System.getProperty("smartManage.testDbPassword");
        var verification = new JdbcTemplate(new DriverManagerDataSource(url, username, password));
        assertThat(verification.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        String database = "smart_manage_development_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        verification.execute("CREATE DATABASE " + database);
        try {
            var source = new DriverManagerDataSource(url.substring(0, url.lastIndexOf('/') + 1) + database, username, password);
            verificationCase.accept(source);
        } finally {
            verification.execute("DROP DATABASE " + database);
        }
    }

    private void prepareEntries(JdbcTemplate jdbc) {
        jdbc.update("UPDATE t_sys_feature SET custom_name='自定义设计',custom_seq=88 WHERE id=570000000000000100");
        jdbc.update("UPDATE t_sys_menu SET name='我的设计器' WHERE id=570000000000000110");
        // 同一用户在菜单原属应用和当前应用都留下过快捷入口，迁移时不能将它们合并到同一作用域。
        jdbc.update("""
                INSERT INTO t_sys_user_home_quick_launch(id,user_id,scope_type,app_id,menu_id,seq) VALUES
                (-103,1,'APPLICATION',31,570000000000000110,9),(-104,1,'SYSTEM',NULL,570000000000000110,17),
                (-105,1,'APPLICATION',32,570000000000000110,3)
                """);
        jdbc.update("""
                INSERT INTO t_sys_permission(id,name,number,source,feature_id)
                VALUES (-111,'测试','custom:dev:link','CUSTOM',570000000000000100)
                """);
        jdbc.update("""
                INSERT INTO t_sys_menu(id,number,name,level,parent_id,app_id,permission_id,enabled)
                SELECT -114,'old_group','分组',0,0,31,permission_id,false FROM t_sys_menu WHERE id=470000000000000004
                """);
        jdbc.update("""
                INSERT INTO t_sys_menu(id,number,name,level,parent_id,app_id,permission_id,feature_id,target_type,external_url,external_open_mode)
                VALUES (-112,'custom_link','分组外链',1,470000000000000004,31,-111,570000000000000100,'EXTERNAL_LINK','https://example.org','NEW_TAB'),
                       (-113,'custom_root','根外链',1,0,31,-111,570000000000000100,'EXTERNAL_LINK','https://example.org','NEW_TAB'),
                       (-115,'disabled_group_link','停用分组外链',1,-114,31,570000000000000101,570000000000000100,'EXTERNAL_LINK','https://example.org','NEW_TAB')
                """);
    }
}
