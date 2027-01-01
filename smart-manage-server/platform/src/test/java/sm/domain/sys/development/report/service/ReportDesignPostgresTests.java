package sm.domain.sys.development.report.service;

import java.util.List;
import java.util.Map;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.appworkspace.model.form.WorkspaceCompareForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceRelationForm;
import sm.domain.sys.development.appworkspace.service.WorkspaceInsightService;
import sm.domain.sys.development.appworkspace.service.WorkspaceResourceService;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class ReportDesignPostgresTests extends BillConversionFixture {
    private static final String APP = "sys.base";
    private static final String KEY = APP + ".project_statistics";
    private static final String SOURCE = APP + ".project_bill";
    private static final String MODEL = """
        {"definition":{"objectKey":"sys.base.project_bill","name":"项目申请","operations":["save"],"plugins":[],"listFields":["budget"],
         "entities":[{"id":"header","key":"head","name":"基本信息","tableName":"t_sys_base_project_bill","fields":[
           {"id":"budget","key":"budget","name":"项目预算","type":"DECIMAL","column":"budget","precision":16,"scale":2}]}],
         "layout":{"id":"root","type":"Flex","children":[{"id":"fields","type":"FieldPanel","children":[
           {"id":"budgetInput","type":"Field","fieldId":"budget"}]}]}}}
        """;

    @Override
    protected void registerProviders() {
        // 验证纯平台设计应用，不依赖任何代码单据。
    }

    private ReportDefinition model(String name) {
        return new ReportDefinition(KEY, name, SOURCE, 1, "budget", "DECIMAL", 2, "元", "STATUS", List.of(), "YEAR");
    }

    @Test
    void staleCoordinatedReportCannotReplaceANewerDraft() {
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(transaction -> {
                transaction.setRollbackOnly();
                publishDesign(MODEL, false);
                var design = context.getBean(ReportDesignService.class);
                var delivery = context.getBean(ReportDelivery.class);
                var saved = design.saveReport(new ReportForms.Save(null, null, model("初始统计"), null));
                var plan = delivery.planDraft(KEY, context.getBean(BillObjectGateway.class).lockDefinition(SOURCE, 1));
                design.saveReport(new ReportForms.Save(saved.id(), saved.version(), model("调整后的统计"), null));
                assertThatThrownBy(() -> delivery.publishDraft(plan)).isInstanceOf(BizException.class);
                var current = design.report(new ReportForms.Open(APP, saved.id()));
                assertThat(current.definition().name()).isEqualTo("调整后的统计");
                assertThat(current.publishedVersion()).isZero();
            });
        }
    }

    @Test
    void reportFollowsItsSourceInWorkspaceAndProtectsLocalHome() {
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(transaction -> {
                transaction.setRollbackOnly();
                publishDesign(MODEL, false);
                var design = context.getBean(ReportDesignService.class);
                var app = new ReportForms.Application(APP);
                assertThat(design.reportCatalog(app).sources()).anySatisfy(source -> {
                    assertThat(source.objectKey()).isEqualTo(SOURCE);
                    assertThat(source.fields()).singleElement().satisfies(field -> assertThat(field.id()).isEqualTo("budget"));
                });
                var saved = design.saveReport(new ReportForms.Save(null, null, model("项目统计"), null));
                assertThat(saved.changed()).isTrue();
                var published = design.publishReport(new ReportForms.Publish(APP, saved.id(), saved.version()));
                assertThat(published.changed()).isFalse();
                var updated = design.saveReport(new ReportForms.Save(published.id(), published.version(), model("预算汇总"), null));
                var reference = new WorkspaceRelationForm(APP, "REPORT", Long.toString(updated.id()));
                var resources = context.getBean(WorkspaceResourceService.class);
                var page = new WorkspacePageForm();
                page.setApplication(APP);
                page.setKind("REPORT");
                page.setKeyword("预算");
                var item = resources.listPage(page).getRecords().getFirst();
                assertThat(item.status()).isEqualTo("CHANGED");
                assertThat(item.sourceKey()).isEqualTo(SOURCE);
                var bill = resources.relations(reference).getFirst();
                assertThat(bill.number()).isEqualTo(SOURCE);
                var back = new WorkspaceRelationForm(APP, "BILL", bill.resourceId());
                assertThat(resources.relations(back)).extracting("number").contains(KEY);
                var insight = context.getBean(WorkspaceInsightService.class);
                var comparison = insight.compare(new WorkspaceCompareForm(reference, null, null));
                assertThat(comparison.versions()).containsExactly("DRAFT", "1");
                assertThat(comparison.changes()).extracting("path").containsExactly("name");
                assertThat(comparison.relations()).singleElement().satisfies(link -> assertThat(link.requiredVersion()).isEqualTo("1"));
                assertThat(insight.compare(new WorkspaceCompareForm(back, null, null)).relations()).anyMatch(link -> link.reverse() && KEY.equals(link.resource().number()));
                var home = new HomeLayout(List.of(new HomeLayout.Card(KEY, "本年预算", "TOTAL", 2)));
                var layout = design.saveHomeLayout(new ReportForms.SaveHome(APP, 0, home));
                design.publishHomeLayout(new ReportForms.PublishHome(APP, layout.version()));
                assertThat(context.getBean(ReportQueryService.class).home(app)).isEqualTo(home);
                var count = new ReportDefinition(KEY, "项目数量", SOURCE, 1, null, null, null, null, "STATUS", List.of(), "YEAR");
                var draft = design.saveReport(new ReportForms.Save(updated.id(), updated.version(), count, null));
                assertThatThrownBy(() -> design.publishReport(new ReportForms.Publish(APP, draft.id(), draft.version())))
                        .isInstanceOf(BizException.class).hasMessageContaining("合计指标");
                assertThat(context.getBean(ReportQueryService.class).query(new ReportForms.Query(KEY, null, null, null)).definition()).isEqualTo(model("项目统计"));
            });
        }
    }

    @Test
    void rejectsInvalidBindingsBeforeRegistration() {
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            publishDesign(MODEL, false);
            var design = context.getBean(ReportDesignService.class);
            var bad = new ReportDefinition(KEY, "预算", SOURCE, 1, "budget", "DECIMAL", 3, "元", "MONTH", List.of(), "MONTH");
            assertThatThrownBy(() -> design.saveReport(new ReportForms.Save(null, null, bad, null))).isInstanceOf(BizException.class).hasMessageContaining("精度");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_sys_report WHERE report_key=?", Integer.class, KEY)).isZero();
            assertThatThrownBy(() -> ReportChecks.application(APP + ".home")).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> ReportChecks.layout(APP, new HomeLayout(List.of(new HomeLayout.Card("sys.across.total", "其他应用", "CHART", 2))), Map.of())).isInstanceOf(BizException.class);
        });
    }
}
