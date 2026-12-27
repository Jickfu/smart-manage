package sm.infrastructure.persistence;

import java.util.List;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.Configuration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class DomainFlywayMigrationStrategyTests {
    @Test
    void disabledBusinessKeepsExistingPlatformOnlyBehavior() {
        Flyway platform = mock(Flyway.class);
        new DomainFlywayMigrationStrategy(List.of()).migrate(platform);
        verify(platform).migrate();
        verifyNoMoreInteractions(platform);
    }

    @Test
    void platformFailurePreventsBusinessInitialization() {
        Flyway platform = platform();
        when(platform.migrate()).thenThrow(new IllegalStateException("平台迁移失败"));
        assertThrows(IllegalStateException.class, () -> strategy().migrate(platform));
        verify(platform, never()).info();
        verify(platform.getConfiguration(), never()).getDataSource();
    }

    @Test
    void insufficientPlatformVersionPreventsBusinessInitialization() {
        Flyway platform = platform();
        MigrationInfoService info = mock(MigrationInfoService.class);
        MigrationInfo current = mock(MigrationInfo.class);
        when(platform.info()).thenReturn(info);
        when(info.current()).thenReturn(current);
        when(current.getVersion()).thenReturn(MigrationVersion.fromVersion("1"));
        assertThrows(IllegalStateException.class, () -> strategy().migrate(platform));
        verify(platform.getConfiguration(), never()).getDataSource();
    }

    @Test
    void sharedHistoryOrOverlappingLocationsAreRejectedBeforeAnyMigration() {
        Flyway platform = platform();
        Configuration configuration = platform.getConfiguration();
        when(configuration.getTable()).thenReturn("flyway_test_domain_schema_history");
        assertThrows(IllegalArgumentException.class, () -> strategy().migrate(platform));
        when(configuration.getTable()).thenReturn("flyway_schema_history");
        when(configuration.getLocations()).thenReturn(new Location[]{new Location("classpath:db")});
        assertThrows(IllegalArgumentException.class, () -> strategy().migrate(platform));
        verify(platform, never()).migrate();
    }

    @Test
    void invalidRequiredVersionIsRejectedBeforePlatformMutation() {
        Flyway platform = platform();
        for (String version : new String[]{"", "0", "latest", "-1"}) {
            DomainMigration properties = new DomainMigration("test", "classpath:db/test-domain", "flyway_test_domain_schema_history", version);
            assertThrows(IllegalArgumentException.class,
                    () -> new DomainFlywayMigrationStrategy(List.of(properties)).migrate(platform));
        }
        verify(platform, never()).migrate();
    }

    @Test
    void laterDomainConfigurationIsCheckedBeforeAnyChainWrites() {
        var platform = platform();
        for (var second : List.of(
                new DomainMigration("other", "classpath:db/other", "flyway_other_schema_history", "latest"),
                new DomainMigration("other", "classpath:db/other", "flyway_schema_history", "2"),
                new DomainMigration("other", "classpath:db/platform", "flyway_other_schema_history", "2"),
                new DomainMigration("other", "classpath:db/test-domain/nested", "flyway_other_schema_history", "2"),
                new DomainMigration("other", "classpath:db/./test-domain/", "flyway_other_schema_history", "2"))) {
            var strategy = new DomainFlywayMigrationStrategy(List.of(firstDomain(), second));
            assertThrows(IllegalArgumentException.class, () -> strategy.migrate(platform));
        }
        verify(platform, never()).migrate();
        verify(platform.getConfiguration(), never()).getDataSource();
    }

    @Test
    void allMinimumVersionsMustBeMetBeforeStartingTheFirstDomain() {
        var platform = platform();
        var info = mock(MigrationInfoService.class);
        var current = mock(MigrationInfo.class);
        when(platform.info()).thenReturn(info);
        when(info.current()).thenReturn(current);
        when(current.getVersion()).thenReturn(MigrationVersion.fromVersion("2"));
        var second = new DomainMigration("other", "classpath:db/other", "flyway_other_schema_history", "3");
        var strategy = new DomainFlywayMigrationStrategy(List.of(firstDomain(), second));

        assertThrows(IllegalStateException.class, () -> strategy.migrate(platform));
        verify(platform).migrate();
        verify(platform).info();
        verify(platform.getConfiguration(), never()).getDataSource();
    }

    private static DomainMigration firstDomain() {
        return new DomainMigration("test", "classpath:db/test-domain", "flyway_test_domain_schema_history", "2");
    }

    private static DomainFlywayMigrationStrategy strategy() {
        return new DomainFlywayMigrationStrategy(List.of(firstDomain()));
    }

    private static Flyway platform() {
        Flyway platform = mock(Flyway.class);
        Configuration configuration = mock(Configuration.class);
        when(platform.getConfiguration()).thenReturn(configuration);
        when(configuration.getTable()).thenReturn("flyway_schema_history");
        when(configuration.getLocations()).thenReturn(new Location[]{new Location("classpath:db/platform/migration")});
        return platform;
    }
}
