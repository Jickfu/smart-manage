package sm.domain.demo.office;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.service.WorkspaceCatalogService;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusinessCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

/** 独立测试应用使用真实差旅定义与业务数据，目录及对象表随用例事务回滚。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelLifecyclePostgresTests extends TravelSolutionFixture {
    private static final String APPLICATION = "demo.trip_lab";
    private static final String TRAVEL = APPLICATION + ".travel";
    private static final String EXPENSE = APPLICATION + ".expense";

    private String sample(String file) {
        try {
            return Files.readString(Path.of("docs", "office", "master-data", file))
                    .replace("demo.office.", APPLICATION + ".").replace("t_demo_", "t_demo_lab_")
                    .replace("createExpense", "labExpense");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private long buildApplication(boolean workflowEnabled) {
        var form = new AppSaveForm();
        form.setNumber("trip_lab");
        form.setName("差旅独立验证");
        form.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='demo'", Long.class));
        var app = context.getBean(AppDevelopmentService.class).create(form, null);
        assertThat(context.getBean(WorkspaceGroupService.class).catalog()).anyMatch(item -> item.id() == app && item.managed() && !item.enabled() && !item.launched());
        publishDesign(sample("project_category.bill.json"), false);
        publishDesign(sample("travel_project.bill.json"), false);
        publishDesign(sample("travel.bill.json"), workflowEnabled);
        publishDesign(sample("expense.bill.json"), false);
        publishConversion(sample("travel-expense.conversion.json"), null);
        return app;
    }

    private void enableMenus() {
        var workspace = context.getBean(WorkspaceCatalogService.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            var menus = workspace.menus(APPLICATION);
            assertThat(menus.live()).hasSize(4).allMatch(item -> !item.enabled());
            var enabled = menus.live().stream().map(item -> new WorkspaceMenuForm(item.menu(), item.parentNumber(), true)).toList();
            workspace.saveMenus(new WorkspaceMenusSaveForm(APPLICATION, menus.baseline(), null, null, enabled));
            var pending = workspace.menus(APPLICATION);
            assertThat(pending.live()).allMatch(item -> !item.enabled());
            workspace.applyMenus(new WorkspaceMenusCommandForm(APPLICATION, pending.id(), pending.version()));
            assertThat(workspace.menus(APPLICATION).live()).allMatch(WorkspaceMenuForm::enabled);
        }
    }

    private void takeOffline(long appId) {
        var app = context.getBean(WorkspaceGroupService.class).catalog().stream().filter(item -> item.id() == appId).findFirst().orElseThrow();
        context.getBean(AppDevelopmentService.class).changeStatus(appId, app.version(), false);
    }

    @Test
    void unpublishedApplicationProvidesDesignContractsButNoApprovalRuntime() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var app = buildApplication(true);
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            assertThat(catalog.find(TRAVEL)).isEmpty();
            assertThat(catalog.findForDesign(TRAVEL).orElseThrow().services()).anyMatch(service -> service.code().equals("labExpense"));
            enableMenus();
            assertThatThrownBy(() -> context.getBean(AppDevelopmentService.class).activate(app)).isInstanceOf(BizException.class).hasMessageContaining("工作流");
            assertThat(catalog.find(TRAVEL)).isEmpty();
        });
    }

    @Test
    void anotherApplicationsPublishedReferencePreventsTakingItsProviderOffline() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long app = buildApplication(false);
            var apps = context.getBean(AppDevelopmentService.class);
            enableMenus();
            apps.activate(app);
            // 保留分类的引用键，在办公应用发布一个独立项目，模拟真实跨应用消费。
            publishDesign(sample("travel_project.bill.json").replace(APPLICATION + ".travel_project", "demo.office.travel_project")
                    .replace("t_demo_lab_travel_project", "t_demo_travel_project"), false);
            assertThatThrownBy(() -> takeOffline(app)).isInstanceOf(BizException.class)
                    .hasMessageContaining("demo.office.travel_project");
            assertThat(context.getBean(WorkspaceGroupService.class).catalog()).anyMatch(item -> item.id() == app && item.enabled());
        });
    }

    @Test
    void createArrangeActivatePushAndReopenWithTheSameIdentity() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long app = buildApplication(false);
            var apps = context.getBean(AppDevelopmentService.class);
            var gateway = context.getBean(BillObjectGateway.class);
            assertThatThrownBy(() -> gateway.read(TRAVEL, 1, 1L)).isInstanceOf(BizException.class);
            enableMenus();
            apps.activate(app);
            var runtime = context.getBean(BillRuntimeService.class);
            var category = runtime.save(new BillSaveForm(APPLICATION + ".project_category", 1, 1L, null, null, null, Map.of("name", "实施"), Map.of(), null, "EAST", null));
            var project = runtime.save(new BillSaveForm(APPLICATION + ".travel_project", 1, 1L, null, null, null,
                    Map.of("name", "杭州交付", "category", category, "limitAmount", "6000.00"), Map.of(), null, "HZ", null));
            var day = LocalDate.of(2030, 5, 1);
            long id = submitTravel(TRAVEL, day, Map.of("project", project));
            var travel = gateway.read(TRAVEL, 1, id);
            assertThat(travel.head().values()).containsEntry("applicationLimit", "6000.00");
            long rule = jdbc.queryForObject("SELECT id FROM t_sys_bill_conversion WHERE number='labExpense'", Long.class);
            var push = context.getBean(BillPushService.class);
            var command = new PushExecuteForm(TRAVEL, id, 1L, travel.header().version(), day, rule, 1, UUID.randomUUID().toString());
            var result = push.execute(command);
            takeOffline(app);
            assertThatThrownBy(() -> gateway.read(EXPENSE, 1, result.id())).isInstanceOf(BizException.class);
            assertThat(context.getBean(WorkspaceGroupService.class).catalog()).anyMatch(item -> item.id() == app && !item.enabled() && item.launched());
            apps.activate(app);
            assertThat(push.execute(command).id()).isEqualTo(result.id());
            assertThat(gateway.read(EXPENSE, 1, result.id()).head().values()).containsEntry("applicationLimit", "6000.00");
        });
    }
}
