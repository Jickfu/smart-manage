package sm.infrastructure.persistence;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

/** 平台与领域分别记账、顺序迁移；领域失败不会伪装成平台事务已回滚。 */
final class DomainFlywayMigrationStrategy implements FlywayMigrationStrategy {
    private static final MigrationVersion INITIAL_VERSION = MigrationVersion.fromVersion("0");
    private final List<DomainMigration> domains;

    DomainFlywayMigrationStrategy(List<DomainMigration> domains) {
        this.domains = List.copyOf(domains);
    }

    @Override
    public void migrate(Flyway platform) {
        if (domains.isEmpty()) {
            platform.migrate();
            return;
        }
        // 先检查全部声明，再迁移一次平台。后序领域的配置或版本要求不能在前序领域写入后才发现。
        MigrationVersion minimumVersion = requireConfiguration(platform);
        platform.migrate();
        MigrationInfo current = platform.info().current();
        if (current == null || current.getVersion() == null
                || current.getVersion().compareTo(minimumVersion) < 0) {
            throw new IllegalStateException("领域迁移要求平台数据库至少达到版本 " + minimumVersion);
        }

        for (var domain : domains) {
            migrateDomain(platform, domain);
        }
    }

    private void migrateDomain(Flyway platform, DomainMigration properties) {
        FluentConfiguration businessConfiguration = Flyway.configure()
                .dataSource(platform.getConfiguration().getDataSource())
                .locations(properties.location())
                .table(properties.table())
                .validateMigrationNaming(true)
                .validateOnMigrate(true)
                .outOfOrder(false)
                .cleanDisabled(true)
                .ignoreMigrationPatterns(new String[0])
                .failOnMissingLocations(true)
                // 平台迁移完成后 schema 必然非空。仅给新领域历史表登记 0，不跳过任何领域 V1+。
                .baselineOnMigrate(true)
                .baselineVersion(INITIAL_VERSION)
                .baselineDescription("domain-chain-initialized");
        String defaultSchema = platform.getConfiguration().getDefaultSchema();
        if (defaultSchema != null) {
            businessConfiguration.defaultSchema(defaultSchema);
        }
        businessConfiguration.schemas(platform.getConfiguration().getSchemas());
        Flyway business = businessConfiguration.load();
        MigrationInfo[] migrations = business.info().all();
        boolean hasVersionedMigration = false;
        for (MigrationInfo migration : migrations) {
            if (migration.getVersion() == null || migration.getType().isSynthetic()) {
                continue;
            }
            if (migration.getVersion().compareTo(INITIAL_VERSION) <= 0) {
                throw new IllegalStateException("领域迁移版本必须大于 0；版本 0 专用于初始化领域历史表");
            }
            hasVersionedMigration = true;
        }
        if (!hasVersionedMigration) {
            throw new IllegalStateException("已启用领域迁移，但领域目录没有版本迁移文件");
        }
        business.migrate();
    }

    private MigrationVersion requireConfiguration(Flyway platform) {
        var configuration = platform.getConfiguration();
        var locations = new ArrayList<String>();
        for (Location location : configuration.getLocations()) {
            locations.add(normalizeLocation(location.getDescriptor()));
        }
        MigrationVersion minimumVersion = INITIAL_VERSION;
        for (var domain : domains) {
            if (domain.table().equals(configuration.getTable())) {
                throw new IllegalArgumentException("平台与领域必须使用不同的 Flyway 历史表");
            }
            String businessLocation = normalizeLocation(domain.location());
            if (locations.stream().anyMatch(location -> businessLocation.equals(location)
                    || businessLocation.startsWith(location + "/")
                    || location.startsWith(businessLocation + "/"))) {
                throw new IllegalArgumentException("平台与各领域迁移目录不能相同或互相包含");
            }
            locations.add(businessLocation);
            MigrationVersion required = minimumPlatformVersion(domain);
            if (required.compareTo(minimumVersion) > 0) {
                minimumVersion = required;
            }
        }
        return minimumVersion;
    }

    private static MigrationVersion minimumPlatformVersion(DomainMigration properties) {
        String requiredVersion = properties.minimumPlatformVersion();
        if (requiredVersion == null || !requiredVersion.matches("[0-9]+([._][0-9]+)*")) {
            throw new IllegalArgumentException("领域迁移必须声明有效的 minimum-platform-version");
        }
        MigrationVersion version = MigrationVersion.fromVersion(requiredVersion);
        if (version.compareTo(INITIAL_VERSION) <= 0) {
            throw new IllegalArgumentException("minimum-platform-version 必须大于 0");
        }
        return version;
    }

    private static String normalizeLocation(String location) {
        if (location == null || location.isBlank() || location.matches(".*[?*].*")) {
            throw new IllegalArgumentException("迁移目录必须明确指定，不能使用通配符");
        }
        if (location.startsWith("filesystem:")) {
            return "filesystem:" + Path.of(location.substring("filesystem:".length()))
                    .toAbsolutePath().normalize().toString().replace('\\', '/');
        }
        if (location.startsWith("classpath:")) {
            String path = location.substring("classpath:".length()).replace('\\', '/');
            if (path.isBlank() || path.startsWith("/")) {
                throw new IllegalArgumentException("classpath 迁移目录必须是明确的相对路径");
            }
            return "classpath:" + Path.of(path).normalize().toString().replace('\\', '/').replaceAll("/+$", "");
        }
        throw new IllegalArgumentException("迁移目录必须使用 classpath: 或 filesystem: 前缀");
    }
}
