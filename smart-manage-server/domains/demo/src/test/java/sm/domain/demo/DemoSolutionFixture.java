package sm.domain.demo;

import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.service.WorkspaceCatalogService;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.workflow.WorkflowSubmission;
import sm.test.BillConversionFixture;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** 不同样板共用验证库、申请人和独立应用的开发目录。 */
public abstract class DemoSolutionFixture extends BillConversionFixture {
    protected final WorkflowSubmission workflow = mock(WorkflowSubmission.class);

    @BeforeAll
    protected static void migrate() {
        var database = new PostgresWriteFixture().jdbc;
        assertThat(database.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        var platform = Flyway.configure().dataSource(database.getDataSource()).locations("classpath:db/platform/migration")
                .cleanDisabled(true).validateMigrationNaming(true).load();
        try (var migration = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            migration.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    @Override
    protected void registerProviders() {
        var users = mock(UserReferenceReader.class);
        when(users.requireEnabled(1L)).thenReturn(new UserReference(1L, "TEST", "原申请人", "applicant", null, true));
        var members = mock(OrganizationMemberReader.class);
        when(members.availableOrgIds(1L)).thenReturn(List.of(1L));
        context.registerBean(WorkflowSubmission.class, () -> workflow);
        context.registerBean(UserReferenceReader.class, () -> users);
        context.registerBean(OrganizationMemberReader.class, () -> members);
    }

    protected long createApplication(String number, String name) {
        var form = new AppSaveForm();
        form.setNumber(number);
        form.setName(name);
        form.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='demo'", Long.class));
        var app = context.getBean(AppDevelopmentService.class).create(form, null);
        assertThat(context.getBean(WorkspaceGroupService.class).catalog()).anyMatch(item -> item.id() == app && item.managed() && !item.enabled() && !item.launched());
        return app;
    }

    protected void enableMenus(String application, int count) {
        var workspace = context.getBean(WorkspaceCatalogService.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            var menus = workspace.menus(application);
            assertThat(menus.live()).hasSize(count).allMatch(item -> !item.enabled());
            var enabled = menus.live().stream().map(item -> new WorkspaceMenuForm(item.menu(), item.parentNumber(), true)).toList();
            workspace.saveMenus(new WorkspaceMenusSaveForm(application, menus.baseline(), null, null, enabled));
            var pending = workspace.menus(application);
            assertThat(pending.live()).allMatch(item -> !item.enabled());
            workspace.applyMenus(new WorkspaceMenusCommandForm(application, pending.id(), pending.version()));
            assertThat(workspace.menus(application).live()).allMatch(WorkspaceMenuForm::enabled);
        }
    }
}
