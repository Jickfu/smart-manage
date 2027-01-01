package sm.domain.demo.office;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Action;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Status;
import sm.domain.sys.development.appsolution.service.ApplicationReleaseService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.service.ReportDesignService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelReleasePostgresTests extends TravelSolutionFixture {
    private static final String APP = "demo.office";
    private static final String COPY = "demo.trip_copy";
    private static final String COUNT = APP + ".expense_count";
    private static final Path EXAMPLES = Path.of("docs", "office");

    @Test
    void cloneRewritesTravelEndpointsMenuGroupingAndHomeWithoutCopyingDataOrActivation() throws IOException {
        String travel = Files.readString(EXAMPLES.resolve("travel.bill.json"));
        String expense = Files.readString(EXAMPLES.resolve("expense.bill.json"));
        String rule = Files.readString(EXAMPLES.resolve("travel-expense.conversion.json"));
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var groups = context.getBean(WorkspaceGroupService.class);
                var parent = groups.saveGroup(new WorkspaceGroupSaveForm(APP, null, null, "office", "办公", null, 1));
                var group = groups.saveGroup(new WorkspaceGroupSaveForm(APP, null, null, "trip", "差旅", parent.id(), 1));
                groups.saveGroup(new WorkspaceGroupSaveForm(APP, null, null, "blank", "待配置", parent.id(), 2));
                var designs = context.getBean(BillDesignService.class);
                var draft = designs.save(new BillDesignForm(null, null, definition(travel), group.id()));
                designs.publish(new BillDesignForm(SOURCE, draft.version(), null));
                publishDesign(expense, false);
                publishConversion(rule, null);
                publishStatistics();
                var service = context.getBean(ApplicationReleaseService.class);
                var resources = service.catalog(new ApplicationReleaseForm.Catalog(APP, Mode.COPY)).items();
                assertThat(resources).hasSize(5);
                var choices = resources.stream().map(item -> {
                    var tables = new LinkedHashMap<String, String>();
                    item.tables().forEach((section, name) -> tables.put(section, name + "_copy"));
                    String key = item.kind() == Kind.RULE ? "copyExpense" : item.key().replace(APP, COPY);
                    return new Choice(item.kind(), item.key(), Action.COPY, key, tables);
                }).toList();
                var checked = inspect(Mode.COPY, choices);
                assertThat(checked.issues()).isEmpty();
                assertThat(count("SELECT count(*) FROM t_sys_app WHERE number='trip_copy'")).isZero();
                var command = execute(checked);
                var result = service.execute(command);
                assertThat(result.issues()).isEmpty();
                assertThat(result.status()).isEqualTo(Status.SUCCESS);
                assertThat(service.execute(command)).isEqualTo(result);
                assertThat(count("SELECT count(*) FROM t_sys_app WHERE number='trip_copy' AND NOT enabled")).isOne();
                assertThat(count("SELECT count(*) FROM t_demo_travel_copy")).isZero();
                var copiedGroups = groups.groups(COPY);
                var root = copiedGroups.stream().filter(item -> "office".equals(item.number())).findFirst().orElseThrow();
                assertThat(root.id()).isNotEqualTo(parent.id());
                assertThat(copiedGroups).filteredOn(item -> root.id().equals(item.parentId()))
                        .extracting(item -> item.number()).containsExactlyInAnyOrder("trip", "blank");
                assertThat(count("""
                    SELECT count(*) FROM t_sys_workspace_member member JOIN t_sys_workspace_group groups ON member.group_id=groups.id
                    JOIN t_sys_bill_design design ON member.resource_id=design.id::text
                    WHERE groups.number='trip' AND design.object_key='demo.trip_copy.travel'
                    """)).isOne();
                assertThat(count("""
                    SELECT count(*) FROM t_sys_bill_conversion WHERE number='copyExpense'
                    AND source_key='demo.trip_copy.travel' AND target_key='demo.trip_copy.expense'
                    """)).isOne();
                assertThat(count("SELECT count(*) FROM t_sys_report WHERE report_key='demo.trip_copy.expense_count' AND source_key='demo.trip_copy.expense'")).isOne();
                assertThat(jdbc.queryForObject("SELECT draft FROM t_sys_app_home WHERE application=?", String.class, COPY))
                        .contains(COPY + ".expense_count").doesNotContain(COUNT);
                assertThat(service.list(new ApplicationReleaseForm.ListPlans(APP))).singleElement().satisfies(summary -> assertThat(summary.status()).isEqualTo(Status.SUCCESS));
            });
        }
    }

    @Test
    void changedDraftInvalidatesCheckedBatchAndRecheckRebindsReportAndConversion() throws IOException {
        String travel = Files.readString(EXAMPLES.resolve("travel.bill.json"));
        String expense = Files.readString(EXAMPLES.resolve("expense.bill.json"));
        String rule = Files.readString(EXAMPLES.resolve("travel-expense.conversion.json"));
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishDesign(travel, false);
                publishDesign(expense, false);
                publishConversion(rule, null);
                publishStatistics();
                var designs = context.getBean(BillDesignService.class);
                int version = count("SELECT version FROM t_sys_bill_design WHERE object_key='demo.office.expense'");
                var changed = designs.save(new BillDesignForm(TARGET, version, definition(expense.replace("差旅报销", "差旅费报销"))));
                var service = context.getBean(ApplicationReleaseService.class);
                var resources = service.catalog(new ApplicationReleaseForm.Catalog(APP, Mode.PUBLISH)).items();
                var choices = resources.stream().map(item -> new Choice(item.kind(), item.key(), item.changed() ? Action.PUBLISH : Action.REBIND, item.key(), item.tables())).toList();
                var partial = inspect(Mode.PUBLISH, choices.stream().filter(item -> TARGET.equals(item.key())).toList());
                assertThat(partial.issues()).anyMatch(issue -> issue.contains("createExpense") && issue.contains(COUNT));
                var checked = inspect(Mode.PUBLISH, choices);
                assertThat(checked.issues()).isEmpty();
                designs.save(new BillDesignForm(TARGET, changed.version(), definition(expense.replace("差旅报销", "最新报销"))));
                var failed = service.execute(execute(checked));
                assertThat(failed.status()).isEqualTo(Status.FAILED);
                assertThat(count("SELECT published_version FROM t_sys_bill_design WHERE object_key='demo.office.expense'")).isOne();
                var updated = service.check(new ApplicationReleaseForm.Check(failed.id(), failed.version()));
                assertThat(updated.issues()).isEmpty();
                var result = service.execute(execute(updated));
                assertThat(result.issues()).isEmpty();
                assertThat(result.status()).isEqualTo(Status.SUCCESS);
                assertThat(count("SELECT published_version FROM t_sys_bill_design WHERE object_key='demo.office.expense'")).isEqualTo(2);
                assertThat(count("SELECT source_version FROM t_sys_report WHERE report_key='demo.office.expense_count'")).isEqualTo(2);
                assertThat(count("SELECT target_version FROM t_sys_bill_conversion WHERE number='createExpense'")).isEqualTo(2);
            });
        }
    }

    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"BILL", "RULE", "REPORT", "HOME"})
    void missingPublishedVersionCannotBeReplacedByADraft(Kind kind) throws IOException {
        String travel = Files.readString(EXAMPLES.resolve("travel.bill.json"));
        String expense = Files.readString(EXAMPLES.resolve("expense.bill.json"));
        String rule = Files.readString(EXAMPLES.resolve("travel-expense.conversion.json"));
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishDesign(travel, false);
                publishDesign(expense, false);
                publishConversion(rule, null);
                publishStatistics();
                var service = context.getBean(ApplicationReleaseService.class);
                // 只破坏指针，原始版本和完整草稿仍在。两种入口均须明确指出缺失的资源和版本。
                String key = switch (kind) {
                    case BILL -> {
                        jdbc.update("UPDATE t_sys_bill_design SET published_version=2 WHERE object_key=?", SOURCE);
                        yield SOURCE;
                    }
                    case RULE -> {
                        jdbc.update("UPDATE t_sys_bill_conversion SET published_version=2 WHERE number='createExpense'");
                        yield "createExpense";
                    }
                    case REPORT -> {
                        jdbc.update("UPDATE t_sys_report SET published_version=2 WHERE report_key=?", COUNT);
                        yield COUNT;
                    }
                    case HOME -> {
                        jdbc.update("UPDATE t_sys_app_home SET published_version=2 WHERE application=?", APP);
                        yield APP;
                    }
                    default -> throw new AssertionError(kind);
                };
                for (var mode : Mode.values()) {
                    assertThatThrownBy(() -> service.catalog(new ApplicationReleaseForm.Catalog(APP, mode)))
                            .isInstanceOf(BizException.class).hasMessageContaining(key).hasMessageContaining("缺少发布版本 V2");
                }
            });
        }
    }

    @ParameterizedTest
    @EnumSource(value = Action.class, names = {"COPY", "SHARE", "REPLACE"})
    void groupedProjectRequiresAnExplicitCategoryMapping(Action action) throws IOException {
        var samples = EXAMPLES.resolve("master-data");
        String category = Files.readString(samples.resolve("project_category.bill.json"));
        String project = Files.readString(samples.resolve("travel_project.bill.json"));
        String categoryKey = APP + ".project_category";
        String alternative = APP + ".office_category";
        String projectKey = APP + ".travel_project";
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishDesign(category, false);
                publishDesign(project, false);
                if (action == Action.REPLACE) {
                    publishDesign(category.replace("project_category", "office_category"), false);
                }
                var service = context.getBean(ApplicationReleaseService.class);
                var catalog = service.catalog(new ApplicationReleaseForm.Catalog(APP, Mode.COPY));
                var choices = catalog.items().stream().filter(item -> !alternative.equals(item.key())).map(item -> {
                    if (item.key().equals(categoryKey) && action != Action.COPY) {
                        return new Choice(Kind.BILL, categoryKey, action, action == Action.SHARE ? categoryKey : alternative, java.util.Map.of());
                    }
                    var tables = new LinkedHashMap<String, String>();
                    item.tables().forEach((section, table) -> tables.put(section, table + "_copy"));
                    return new Choice(Kind.BILL, item.key(), Action.COPY, item.key().replace(APP, COPY), tables);
                }).toList();
                var omitted = inspect(Mode.COPY, choices.stream().filter(item -> item.key().equals(projectKey)).toList());
                assertThat(omitted.issues()).anyMatch(issue -> issue.contains(categoryKey));
                var checked = inspect(Mode.COPY, choices);
                assertThat(checked.issues()).isEmpty();
                var result = service.execute(execute(checked));
                assertThat(result.issues()).isEmpty();
                String expected = action == Action.COPY ? COPY + ".project_category" : action == Action.SHARE ? categoryKey : alternative;
                var copied = jdbc.queryForObject("SELECT draft FROM t_sys_bill_design WHERE object_key=?", String.class, COPY + ".travel_project");
                assertThat(copied).contains(expected);
                assertThat(count("SELECT count(*) FROM t_sys_bill_design WHERE object_key='demo.trip_copy.project_category'")).isEqualTo(action == Action.COPY ? 1 : 0);
            });
        }
    }

    private void publishStatistics() {
        var service = context.getBean(ReportDesignService.class);
        var report = new ReportDefinition(COUNT, "报销单数", TARGET, 1, null, null, null, null, "STATUS", List.of(), "MONTH");
        var draft = service.saveReport(new ReportForms.Save(null, null, report, null));
        service.publishReport(new ReportForms.Publish(APP, draft.id(), draft.version()));
        var layout = new HomeLayout(List.of(new HomeLayout.Card(COUNT, "报销单数", "COUNT", 1)));
        var saved = service.saveHomeLayout(new ReportForms.SaveHome(APP, 0, layout));
        service.publishHomeLayout(new ReportForms.PublishHome(APP, saved.version()));
    }

    private int count(String statement) {
        return jdbc.queryForObject(statement, Integer.class);
    }

    private BillDefinitionForm definition(String body) {
        return json.treeToValue(json.readTree(body).required("definition"), BillDefinitionForm.class);
    }

    private ApplicationReleaseVO inspect(Mode mode, List<Choice> items) {
        var service = context.getBean(ApplicationReleaseService.class);
        var view = service.save(new ApplicationReleaseForm(null, null, APP, mode, mode == Mode.COPY ? COPY : APP, "差旅副本", items));
        return service.check(new ApplicationReleaseForm.Check(view.id(), view.version()));
    }

    private static ApplicationReleaseForm.Execute execute(ApplicationReleaseVO view) {
        return new ApplicationReleaseForm.Execute(view.id(), view.version(), UUID.randomUUID().toString());
    }
}
