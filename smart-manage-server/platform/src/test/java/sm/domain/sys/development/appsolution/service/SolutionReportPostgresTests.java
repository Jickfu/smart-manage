package sm.domain.sys.development.appsolution.service;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.base.menu.service.MenuArrangementService;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Action;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.billprint.model.form.PrintForms;
import sm.domain.sys.development.billprint.service.PrintDesignService;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.service.ReportDesignService;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 来源端与接收端分别回滚。跨环境只传递正式下载的制品，故意让两端发布版本不同。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SolutionReportPostgresTests extends BillConversionFixture {
    private static final String APP = "sys.report_lab";
    private static final String BILL = APP + ".expense";
    private static final String REPORT = APP + ".analysis";
    private static final String DESIGN = """
            {"objectKey":"sys.report_lab.expense","name":"报销单","operations":["save"],"plugins":[],"listFields":["actual"],
             "entities":[{"id":"header","key":"head","name":"基本信息","tableName":"t_sys_report_lab_expense","fields":[
               {"id":"actual","key":"actual","name":"报销金额","type":"DECIMAL","column":"actual","precision":16,"scale":2}]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"fields","type":"FieldPanel","children":[
               {"id":"actualInput","type":"Field","fieldId":"actual"}]}]}}
            """;

    @Override
    protected void registerProviders() {
        // 只使用平台的设计单据与报表发布器。
    }

    private void publishBill() {
        var app = new AppSaveForm();
        app.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='sys'", Long.class));
        app.setNumber("report_lab");
        app.setName("费用统计验证");
        context.getBean(AppDevelopmentService.class).create(app, null);
        var designs = context.getBean(BillDesignService.class);
        Integer version = null;
        for (String name : List.of("报销单", "费用报销")) {
            var model = json.readValue(DESIGN.replace("报销单", name), BillDefinitionForm.class);
            var saved = designs.save(new BillDesignForm(BILL, version, model));
            version = designs.publish(new BillDesignForm(BILL, saved.version(), null)).version();
        }
    }

    @Test
    void printDraftIsPublishedAndCopiedAgainstTheActualBillVersion() {
        try (var permissions = org.mockito.Mockito.mockStatic(cn.dev33.satoken.stp.StpUtil.class)) {
            permissions.when(() -> cn.dev33.satoken.stp.StpUtil.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishBill();
                var key = APP + ".expense_print";
                var definition = new PrintTemplate(key, "费用清单", BILL, 2, "BILL", true, true, "A4", false, 12, 10, 24,
                        "费用清单", "", "", true, true, false, true, false, List.of("actual"), null, List.of(), null, List.of(), Map.of());
                context.getBean(PrintDesignService.class).save(new PrintForms.Draft(0, definition));
                var publication = context.getBean(ApplicationReleaseService.class);
                var target = "sys.report_copy";
                for (var mode : List.of(Mode.PUBLISH, Mode.COPY)) {
                    boolean copy = mode == Mode.COPY;
                    var app = copy ? target : APP;
                    var objects = publication.catalog(new ApplicationReleaseForm.Catalog(APP, mode)).items();
                    var source = objects.stream().filter(item -> item.kind() == Kind.BILL).findFirst().orElseThrow();
                    var tables = copy ? Map.of("header", "t_sys_report_copy_expense") : source.tables();
                    var choices = List.of(new Choice(Kind.BILL, BILL, copy ? Action.COPY : Action.REBIND, app + ".expense", tables),
                            new Choice(Kind.PRINT, key, copy ? Action.COPY : Action.PUBLISH, app + ".expense_print", Map.of()));
                    var saved = publication.save(new ApplicationReleaseForm(null, null, APP, mode, app, "费用清单副本", choices));
                    var plan = publication.check(new ApplicationReleaseForm.Check(saved.id(), saved.version()));
                    assertThat(plan.issues()).isEmpty();
                    publication.execute(new ApplicationReleaseForm.Execute(plan.id(), plan.version(), UUID.randomUUID().toString()));
                    var template = context.getBean(PrintDelivery.class).findPublished(app + ".expense_print", false);
                    assertThat(template.definition().sourceVersion()).isEqualTo(copy ? 1 : 2);
                    assertThat(template.definition().sourceKey()).isEqualTo(app + ".expense");
                }
            });
        }
    }

    private static HomeLayout layout(String kind) {
        return new HomeLayout(List.of(new HomeLayout.Card(REPORT, "本月报销", kind, 2)));
    }

    private static String download(AppSolutionService solutions, long id, String release) {
        return Base64.getEncoder().encodeToString(solutions.download(new SolutionDownloadForm(id, release)).content());
    }

    private List<String> releases() {
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishBill();
            var designs = context.getBean(ReportDesignService.class);
            var model = new ReportDefinition(REPORT, "报销统计", BILL, 2, "actual", "DECIMAL", 2, "元", "STATUS", List.of(), "MONTH");
            var saved = designs.saveReport(new ReportForms.Save(null, null, model, null));
            var report = designs.publishReport(new ReportForms.Publish(APP, saved.id(), saved.version()));
            var draft = designs.saveHomeLayout(new ReportForms.SaveHome(APP, 0, layout("TOTAL")));
            var home = designs.publishHomeLayout(new ReportForms.PublishHome(APP, draft.version()));
            var solutions = context.getBean(AppSolutionService.class);
            var partial = solutions.save(new SolutionSaveForm(null, null, "report_lab", "报销统计方案", APP, List.of(BILL), List.of(), List.of()));
            assertThat(partial.directory().issue()).contains(REPORT);
            var selected = solutions.save(new SolutionSaveForm(partial.id(), partial.version(), partial.number(), partial.name(), APP, List.of(BILL), List.of(), List.of(), null, List.of(REPORT)));
            assertThat(selected.directory().homeReports()).containsExactly(REPORT);
            assertThat(selected.directory().homeVersion()).isEqualTo(1);
            assertThat(selected.directory().issue()).isNull();
            assertThat(selected.previousVersions()).isEmpty();
            var first = solutions.publish(new SolutionPublishForm(selected.id(), selected.version(), "1.0.0", "交付金额统计",
                    Map.of("BILL:" + BILL, 2, "REPORT:" + REPORT, 1), selected.directory().digest()));

            // 同次升级将合计卡切为计数并移除数值字段。不能依据旧版首页把可原子提交的升级判为冲突。
            var next = designs.saveHomeLayout(new ReportForms.SaveHome(APP, home.version(), layout("COUNT")));
            designs.publishHomeLayout(new ReportForms.PublishHome(APP, next.version()));
            var changed = solutions.detail(new SolutionIdForm(first.id()));
            assertThat(changed.directory().digest()).isNotEqualTo(first.directory().digest());
            var count = new ReportDefinition(REPORT, "报销统计", BILL, 2, null, null, null, null, "STATUS", List.of(), "MONTH");
            var edit = designs.saveReport(new ReportForms.Save(report.id(), report.version(), count, null));
            designs.publishReport(new ReportForms.Publish(APP, edit.id(), edit.version()));
            var latest = solutions.detail(new SolutionIdForm(first.id()));
            assertThat(latest.previousVersions()).isEqualTo(Map.of("BILL:" + BILL, 2, "REPORT:" + REPORT, 1, "HOME:" + APP, 1));
            var second = solutions.publish(new SolutionPublishForm(latest.id(), latest.version(), "1.1.0", "切换单据数",
                    Map.of("BILL:" + BILL, 2, "REPORT:" + REPORT, 2), latest.directory().digest()));
            assertThat(second.previousVersions()).isEqualTo(Map.of("BILL:" + BILL, 2, "REPORT:" + REPORT, 2, "HOME:" + APP, 2));
            assertThat(solutions.catalog().managed()).contains("BILL:" + BILL, "REPORT:" + REPORT).doesNotContain("HOME:" + APP);
            var handover = solutions.download(new SolutionDownloadForm(first.id(), "1.0.0", true));
            assertThat(new String(handover.content(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains("交付金额统计", REPORT + "　V1", "首页卡片").doesNotContain("切换单据数", REPORT + "　V2");
            return List.of(download(solutions, first.id(), "1.0.0"), download(solutions, first.id(), "1.1.0"));
        });
    }

    private void install(String content, String expected, String... kinds) {
        var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        assertThat(plan.issues()).isEmpty();
        assertThat(plan.items()).extracting(SolutionStepVO::kind).containsExactly(kinds);
        var request = new SolutionInstallForm(content, plan.planId(), UUID.randomUUID().toString(), plan.directory() != null && plan.directory().create());
        var service = context.getBean(SolutionInstallService.class);
        var run = service.install(request);
        assertThat(run.status()).as(run.message()).isEqualTo(expected);
        assertThat(service.install(request)).isEqualTo(run);
    }

    private void publishLocalReport(int billVersion) {
        var designs = context.getBean(ReportDesignService.class);
        var model = new ReportDefinition(REPORT, "报销统计", BILL, billVersion, null, null, null, null, "STATUS", List.of(), "MONTH");
        var saved = designs.saveReport(new ReportForms.Save(null, null, model, null));
        designs.publishReport(new ReportForms.Publish(APP, saved.id(), saved.version()));
    }

    @Test
    void directoryUpgradeCanAddAnAliasWithoutTakingOverTheExternalReport() {
        var solutions = context.getBean(AppSolutionService.class);
        var archives = database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishBill();
            var draft = solutions.save(new SolutionSaveForm(null, null, "report_lab", "报销目录", APP, List.of(BILL), List.of(), List.of()));
            var first = solutions.publish(new SolutionPublishForm(draft.id(), draft.version(), "1.0.0", "基础目录",
                    Map.of("BILL:" + BILL, 2), draft.directory().digest()));
            publishLocalReport(2);
            var arrangement = context.getBean(MenuArrangementService.class);
            var appId = jdbc.queryForObject("SELECT id FROM t_sys_app WHERE number='report_lab' FOR UPDATE", Long.class);
            var alias = arrangement.snapshot(appId, true).stream().map(MenuArrangementService.Entry::menu)
                    .filter(item -> "analysis".equals(item.getNumber())).findFirst().orElseThrow();
            alias.setId(null);
            alias.setVersion(null);
            alias.setNumber("expense_totals");
            alias.setName("费用分析");
            arrangement.upsert(List.of(alias), Map.of(), Map.of(alias.getNumber(), true));
            var latest = solutions.detail(new SolutionIdForm(first.id()));
            assertThat(latest.directory().menus()).extracting(item -> item.number()).containsExactlyInAnyOrder("expense", alias.getNumber());
            solutions.publish(new SolutionPublishForm(latest.id(), latest.version(), "1.1.0", "增加统计入口",
                    Map.of("BILL:" + BILL, 2), latest.directory().digest()));
            return List.of(download(solutions, first.id(), "1.0.0"), download(solutions, first.id(), "1.1.0"));
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            install(archives.getFirst(), "SUCCESS", "BILL");
            var blocked = solutions.plan(new SolutionPlanForm(archives.getLast()));
            assertThat(blocked.issues()).anyMatch(issue -> issue.contains(REPORT));
            assertThat(blocked.planId()).isEmpty();
            publishLocalReport(1);
            install(archives.getLast(), "SUCCESS", "BILL");
            assertThat(jdbc.queryForList("""
                    SELECT menu.number FROM t_sys_menu menu JOIN t_sys_permission permission ON permission.id=menu.permission_id
                    WHERE menu.component='sys/report_lab/analysis' AND permission.number='sys:report_lab:analysis:query'
                    """, String.class)).containsExactlyInAnyOrder("analysis", "expense_totals");
            assertThat(jdbc.queryForList("SELECT kind FROM t_sys_app_solution_member WHERE resource_key=?", String.class, REPORT)).isEmpty();
        });
    }

    @Test
    void resourceOnlyUpgradeCannotRemoveTheMetricOfALocalTotalCard() {
        String app = "sys.base";
        String bill = app + ".cost_lab";
        String key = app + ".cost_indicator";
        var archives = database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign("{\"definition\":" + DESIGN.replace(BILL, bill) + "}", false);
            var designs = context.getBean(ReportDesignService.class);
            var model = new ReportDefinition(key, "费用分析", bill, 1, "actual", "DECIMAL", 2, "元", "STATUS", List.of(), "MONTH");
            var saved = designs.saveReport(new ReportForms.Save(null, null, model, null));
            var report = designs.publishReport(new ReportForms.Publish(app, saved.id(), saved.version()));
            var solutions = context.getBean(AppSolutionService.class);
            var selected = solutions.save(new SolutionSaveForm(null, null, "analysis_lab", "费用分析方案", app, List.of(bill), List.of(), List.of(), null, List.of(key)));
            var first = solutions.publish(new SolutionPublishForm(selected.id(), selected.version(), "1.0.0", "金额与单据数", Map.of("BILL:" + bill, 1, "REPORT:" + key, 1)));
            var count = new ReportDefinition(key, "费用分析", bill, 1, null, null, null, null, "STATUS", List.of(), "MONTH");
            var edit = designs.saveReport(new ReportForms.Save(report.id(), report.version(), count, null));
            designs.publishReport(new ReportForms.Publish(app, edit.id(), edit.version()));
            solutions.publish(new SolutionPublishForm(first.id(), first.version(), "1.1.0", "仅单据数", Map.of("BILL:" + bill, 1, "REPORT:" + key, 2)));
            return List.of(download(solutions, first.id(), "1.0.0"), download(solutions, first.id(), "1.1.0"));
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            install(archives.getFirst(), "SUCCESS", "BILL", "REPORT");
            var designs = context.getBean(ReportDesignService.class);
            var layout = new HomeLayout(List.of(new HomeLayout.Card(key, "本地费用合计", "TOTAL", 1)));
            var draft = designs.saveHomeLayout(new ReportForms.SaveHome(app, 0, layout));
            designs.publishHomeLayout(new ReportForms.PublishHome(app, draft.version()));
            var blocked = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(archives.getLast()));
            assertThat(blocked.issues()).singleElement().asString().contains("本地费用合计", key);
            assertThat(blocked.planId()).isEmpty();
        });
    }

    @Test
    void deliversReportAndHomeAgainstTheInstalledBillAndRejectsLocalDraftConflicts() {
        var archives = releases();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            install(archives.getFirst(), "SUCCESS", "BILL", "REPORT", "HOME");
            var reports = context.getBean(ReportDelivery.class);
            assertThat(reports.find(REPORT).definition().sourceVersion()).isEqualTo(1);
            assertThat(reports.home(APP).definition()).isEqualTo(layout("TOTAL"));
            assertThat(jdbc.queryForObject("""
                    SELECT permission.number FROM t_sys_menu menu JOIN t_sys_permission permission ON permission.id=menu.permission_id
                    WHERE menu.component='sys/report_lab/analysis'
                    """, String.class)).isEqualTo("sys:report_lab:analysis:query");
            install(archives.getFirst(), "UNCHANGED", "BILL", "REPORT", "HOME");
            install(archives.getLast(), "SUCCESS", "BILL", "REPORT", "HOME");
            assertThat(reports.find(REPORT).definition().fieldId()).isNull();
            assertThat(reports.home(APP).definition()).isEqualTo(layout("COUNT"));
            assertThat(jdbc.queryForList("SELECT kind FROM t_sys_app_solution_member WHERE resource_key=ANY(?)", String.class,
                    (Object) new String[]{APP, REPORT, BILL})).containsExactlyInAnyOrder("BILL", "REPORT", "HOME");
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            install(archives.getFirst(), "SUCCESS", "BILL", "REPORT", "HOME");
            var version = jdbc.queryForObject("SELECT version FROM t_sys_app_home WHERE application=?", Integer.class, APP);
            context.getBean(ReportDesignService.class).saveHomeLayout(new ReportForms.SaveHome(APP, version, layout("CHART")));
            var preview = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(archives.getLast()));
            assertThat(preview.issues()).isNotEmpty();
            assertThat(preview.planId()).isEmpty();
            assertThat(preview.conflicts()).anyMatch(item -> item.kind().equals("HOME") && item.code().equals("DRAFT") && item.key().equals(APP));
            var designs = context.getBean(ReportDesignService.class);
            var current = designs.homeLayout(new ReportForms.Application(APP));
            assertThat(current.released()).isEqualTo(layout("TOTAL"));
            assertThat(current.definition()).isEqualTo(layout("CHART"));
            designs.saveHomeLayout(new ReportForms.SaveHome(APP, current.version(), current.released()));
            assertThat(context.getBean(ReportDelivery.class).home(APP).definition()).isEqualTo(layout("TOTAL"));
            install(archives.getLast(), "SUCCESS", "BILL", "REPORT", "HOME");
        });
    }

    private static PrintTemplate template(int billVersion, String title) {
        return new PrintTemplate(APP + ".expense_print", "费用清单", BILL, billVersion, "BILL", true, true, "A4", false, 12, 10, 24,
                title, "", "", true, true, false, true, false, List.of("actual"), null, List.of(), null, List.of(), Map.of());
    }

    @Test
    void managedTemplateMustBeRestoredSeparatelyBeforeReplanningTheUpgrade() {
        try (var permissions = org.mockito.Mockito.mockStatic(cn.dev33.satoken.stp.StpUtil.class)) {
            permissions.when(() -> cn.dev33.satoken.stp.StpUtil.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            var designs = context.getBean(PrintDesignService.class);
            var solutions = context.getBean(AppSolutionService.class);
            var key = template(2, "原版").key();
            var archives = database.transaction.execute(status -> {
                status.setRollbackOnly();
                publishBill();
                var saved = designs.save(new PrintForms.Draft(0, template(2, "原版")));
                var published = designs.publish(new PrintForms.Publish(key, saved.version()));
                var plan = solutions.save(new SolutionSaveForm(null, null, "print_lab", "费用打印方案", APP, List.of(BILL), List.of(), List.of(), null, List.of(), List.of(key)));
                solutions.publish(new SolutionPublishForm(plan.id(), plan.version(), "1.0.0", "首次交付",
                        Map.of("BILL:" + BILL, 2, "PRINT:" + key, 1), plan.directory().digest()));
                var changed = designs.save(new PrintForms.Draft(published.version(), template(2, "新版")));
                designs.publish(new PrintForms.Publish(key, changed.version()));
                var next = solutions.detail(new SolutionIdForm(plan.id()));
                solutions.publish(new SolutionPublishForm(next.id(), next.version(), "1.1.0", "调整标题",
                        Map.of("BILL:" + BILL, 2, "PRINT:" + key, 2), next.directory().digest()));
                return List.of(download(solutions, next.id(), "1.0.0"), download(solutions, next.id(), "1.1.0"));
            });
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                install(archives.getFirst(), "SUCCESS", "BILL", "PRINT");
                var application = new PrintForms.Application(APP, key);
                var original = designs.list(application).getFirst();
                assertThat(original.released()).isEqualTo(template(1, "原版"));
                var local = designs.save(new PrintForms.Draft(original.version(), template(1, "现场")));
                var blocked = solutions.plan(new SolutionPlanForm(archives.getLast()));
                assertThat(blocked.planId()).isEmpty();
                assertThat(blocked.conflicts()).singleElement().satisfies(item -> {
                    assertThat(item.code()).isEqualTo("DRAFT");
                    assertThat(item.key()).isEqualTo(key);
                    assertThat(item.sourceVersion()).isEqualTo(2);
                    assertThat(item.localVersion()).isEqualTo(1);
                });
                var latest = designs.list(application).getFirst();
                assertThat(latest.definition()).isEqualTo(local.definition());
                assertThat(latest.released()).isEqualTo(original.released());
                // 原稿被并发修改、正式版换版和带入非正式版的正文均不能作为恢复提交。
                for (var invalid : List.of(new PrintForms.Draft(original.version(), latest.released(), 1),
                        new PrintForms.Draft(latest.version(), latest.released(), 2),
                        new PrintForms.Draft(latest.version(), template(1, "其他"), 1))) {
                    assertThatThrownBy(() -> designs.save(invalid)).isInstanceOf(sm.system.exception.BizException.class);
                }
                assertThat(designs.list(application).getFirst()).isEqualTo(latest);
                var restored = designs.save(new PrintForms.Draft(latest.version(), latest.released(), latest.publishedVersion()));
                assertThat(restored.changed()).isFalse();
                assertThat(restored.publishedVersion()).isEqualTo(1);
                assertThat(restored.version()).isEqualTo(local.version() + 1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_print_version WHERE template_key=?", Integer.class, key)).isEqualTo(1);
                install(archives.getLast(), "SUCCESS", "BILL", "PRINT");
                assertThat(designs.list(application).getFirst().released()).isEqualTo(template(1, "新版"));
            });
        }
    }
}
