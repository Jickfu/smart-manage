package sm.infrastructure.persistence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Properties;
import java.util.TreeMap;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** 保留 Boot 初始化依赖：平台先迁移，再执行已装配领域的独立版本链。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "spring.flyway.enabled", matchIfMissing = true)
public class FlywayMigrationConfig {
    @Bean
    FlywayMigrationStrategy flywayMigrationStrategy() throws IOException {
        var declarations = new ArrayList<DomainMigration>();
        var preflights = new TreeMap<String, String>();
        var identities = new HashSet<String>();
        var tables = new HashSet<String>();
        var locations = new HashSet<String>();
        for (var resource : new PathMatchingResourcePatternResolver()
                .getResources("classpath*:META-INF/smart-manage/migration.properties")) {
            var properties = new Properties();
            try (var input = resource.getInputStream()) {
                properties.load(input);
            }
            var declaration = new DomainMigration(properties.getProperty("id"), properties.getProperty("location"),
                    properties.getProperty("table"), properties.getProperty("minimum-platform-version"));
            if (!identities.add(declaration.id()) || !tables.add(declaration.table())
                    || !locations.add(declaration.location())) {
                throw new IllegalArgumentException("领域迁移标识、历史表或目录重复");
            }
            if (properties.containsKey("preflight")) {
                // 只从同一领域制品读取固定文件，禁止声明外部 SQL 地址。
                if (!"migration-preflight.sql".equals(properties.getProperty("preflight"))) {
                    throw new IllegalArgumentException("领域预检文件名必须为 migration-preflight.sql");
                }
                String check = resource.createRelative("migration-preflight.sql").getContentAsString(StandardCharsets.UTF_8);
                if (check.isBlank()) {
                    throw new IllegalArgumentException("领域预检脚本不能为空");
                }
                preflights.put(declaration.id(), check);
            }
            declarations.add(declaration);
        }
        // 当前可选领域仅依赖平台；按标识稳定排序，不表达可选领域之间的依赖关系。
        declarations.sort(Comparator.comparing(DomainMigration::id));
        return platform -> {
            // 在任何链写入历史之前完成所有已装配领域的预检，避免旧库先被其他链升级。
            preflights.forEach((domain, check) -> preflight(platform, domain, check));
            if (declarations.isEmpty()) {
                platform.migrate();
                return;
            }
            for (var declaration : declarations) {
                new DomainFlywayMigrationStrategy(declaration).migrate(platform);
            }
        };
    }

    static void preflight(Flyway platform, String domain, String check) {
        var configuration = platform.getConfiguration();
        try (var connection = configuration.getDataSource().getConnection()) {
            String schema = configuration.getDefaultSchema();
            if (schema == null) {
                String[] schemas = configuration.getSchemas();
                schema = schemas.length == 0 ? connection.getSchema() : schemas[0];
            }
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY");
                // 限定 Flyway 实际目标，避免 search_path 中其他 schema 里的同名对象被误判。
                if (schema != null) {
                    try (var path = connection.prepareStatement("SELECT pg_catalog.set_config('search_path', pg_catalog.quote_ident(?), true)")) {
                        path.setString(1, schema);
                        path.execute();
                    }
                }
                statement.execute(check);
            } finally {
                connection.rollback();
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("领域 " + domain + " 数据库只读预检失败，已停止所有迁移", failure);
        }
    }
}
