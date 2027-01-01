package sm.domain.demo.office;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.service.WorkspaceCatalogService;
import sm.domain.sys.development.appworkspace.service.WorkspaceReadinessService;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillFieldAccessService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.form.ReportDetailsForm;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;
import sm.domain.sys.development.report.service.ReportDesignService;
import sm.domain.sys.development.report.service.ReportQueryService;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** 将办公样板的差旅报销发布到无专属首页的独立应用，验证菜单、指标、卡片与业务数据使用同一套发布和授权语义。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelReportPostgresTests extends TravelSolutionFixture {
    private static final String APP = "demo.expense_lab";
    private static final String BILL = APP + ".expense";
    private static final String AMOUNT = APP + ".expense_total";
    private static final String COUNT = APP + ".expense_count";
    private static final String BILL_READ = "demo:expense_lab:expense:listPage";
    private static final String AMOUNT_READ = "demo:expense_lab:expense_total:query";
    private static final String COUNT_READ = "demo:expense_lab:expense_count:query";
    private static final ReportForms.Application APPLICATION = new ReportForms.Application(APP);
    private static final LocalDate DAY = LocalDate.of(2030, 5, 6);
    private static final ReportForms.Query QUERY = new ReportForms.Query(AMOUNT, DAY, DAY, null);
    private static final HomeLayout.Card TOTAL_CARD = new HomeLayout.Card(AMOUNT, "实际报销金额", "TOTAL", 2);
    private static final HomeLayout.Card COUNT_CARD = new HomeLayout.Card(COUNT, "报销单数", "COUNT", 1);
    private static final HomeLayout HOME = new HomeLayout(List.of(TOTAL_CARD, COUNT_CARD));
    private boolean selfOnly;

    @Override
    protected DataScope dataScope(long userId, long orgId, String resource, String action) {
        return !selfOnly && BILL.equals(resource) && "READ".equals(action)
                ? new DataScope(false, false, Set.of(orgId), userId)
                : super.dataScope(userId, orgId, resource, action);
    }

    @Test
    void sameAmountOnTwoBillsCountsTwiceButExpandedLinesDoNotMultiplyTotals() throws IOException {
        var model = expenseModel();
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            var report = publishApplication(model);
            var design = context.getBean(ReportDesignService.class);
            var runtime = context.getBean(ReportQueryService.class);
            // 草稿修改分组和首页顺序，运行态须继续使用旧版本。
            var revised = design.saveReport(new ReportForms.Save(report.id(), report.version(), amount("MONTH"), null));
            var home = design.homeLayout(APPLICATION);
            var nextHome = new HomeLayout(List.of(COUNT_CARD, TOTAL_CARD));
            var edited = design.saveHomeLayout(new ReportForms.SaveHome(APP, home.version(), nextHome));
            assertThat(design.report(new ReportForms.Open(APP, report.id())).definition()).isEqualTo(amount("MONTH"));
            assertThat(runtime.home(APPLICATION)).isEqualTo(HOME);

            long first = save(1, "40.10", "59.90");
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (99573,'expense_auditor','报销人','expense_auditor','')");
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary) VALUES (99574,99573,1,'财务',true)");
            long second = save(99573, "100");
            var list = new BillListForm();
            list.setObjectKey(BILL);
            list.setPublishedVersion(1);
            assertThat(context.getBean(BillRuntimeService.class).listPage(list).getTotal()).isEqualTo(3);
            var saved = runtime.query(QUERY);
            assertThat(saved.version()).isOne();
            assertThat(saved.definition()).isEqualTo(amount("STATUS"));
            assertThat(saved.summary()).isEqualTo(new BillStatistics.Summary(2, "200.00", List.of(new BillStatistics.Group("A", 2, "200.00")), false));
            var details = details();
            assertThat(runtime.details(details).getTotal()).isEqualTo(2);
            assertThat(runtime.details(details).getRecords()).extracting(BillStatistics.Row::id).containsExactly(second);
            details.setPageNum(2);
            assertThat(runtime.details(details).getRecords()).extracting(BillStatistics.Row::id).containsExactly(first);

            selfOnly = true;
            assertThat(runtime.query(QUERY).summary().total()).isEqualTo("100.00");
            assertThat(runtime.details(details()).getRecords()).extracting(BillStatistics.Row::id).containsExactly(first);
            design.publishHomeLayout(new ReportForms.PublishHome(APP, edited.version()));
            assertThat(runtime.home(APPLICATION)).isEqualTo(nextHome);
            design.publishReport(new ReportForms.Publish(APP, revised.id(), revised.version()));
            assertThat(runtime.query(QUERY).summary().groups()).containsExactly(new BillStatistics.Group("2030-05", 1, "100.00"));
            assertThatThrownBy(() -> runtime.details(details())).isInstanceOfSatisfying(BizException.class,
                    error -> assertThat(error.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode()));
        });
    }

    @Test
    void reportListAndDerivedFieldGrantsAreRecheckedBeforeCardSummaryAndPage() throws IOException {
        var model = expenseModel();
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            publishApplication(model);
            save(1, "98.01", "1.99");
            var runtime = context.getBean(ReportQueryService.class);
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of(BILL_READ, COUNT_READ, AMOUNT_READ));
            assertThat(runtime.home(APPLICATION)).isEqualTo(HOME);
            assertThat(runtime.query(QUERY).summary().total()).isEqualTo("100.00");
            assertThat(runtime.details(details()).getRecords()).extracting(BillStatistics.Row::value).containsExactly("100.00");

            grant(List.of(BILL_READ, COUNT_READ));
            assertAmountHidden(runtime, List.of(COUNT_CARD));
            grant(List.of(AMOUNT_READ, COUNT_READ));
            assertAmountHidden(runtime, List.of());

            // 收回分录金额读取权，连带禁止单头实际金额和该指标的穿透，独立计数不受影响。
            when(user.isAdministrator()).thenReturn(true);
            var denied = new BillFieldAccessForm.Grant("expenseCosts_amount", List.of(), List.of());
            context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(BILL, 1, 0, List.of(denied)));
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of(BILL_READ, COUNT_READ, AMOUNT_READ));
            assertAmountHidden(runtime, List.of(COUNT_CARD));
            var count = runtime.query(new ReportForms.Query(COUNT, DAY, DAY, null)).summary();
            assertThat(count.count()).isOne();
            assertThat(count.total()).isNull();
        });
    }

    @Test
    void readinessChecksPublishedCardsAndDrillPermissionsWithoutReadingOrCreatingBills() throws IOException {
        var model = expenseModel();
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            publishApplication(model);
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (99513,'expense_verify','报销核对','expense_verify','')");
            jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary) VALUES (99514,99513,1,'财务',true)");
            jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (99515,'报销复核','expense_audit')");
            jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (99516,99513,1,99515)");
            jdbc.update("""
                    INSERT INTO t_sys_role_perms(id,role_id,permission_id)
                    SELECT 99520+row_number() OVER(ORDER BY id),99515,id FROM t_sys_permission
                    WHERE number IN (?,?,?)
                    """, BILL_READ, AMOUNT_READ, COUNT_READ);
            var readiness = context.getBean(WorkspaceReadinessService.class);
            var home = new WorkspaceReadinessForm(APP, null, Scenario.HOME, 99513L, 1L);
            var drill = new WorkspaceReadinessForm(APP, AMOUNT, Scenario.DRILL, 99513L, 1L);
            var report = new WorkspaceReadinessForm(APP, AMOUNT, Scenario.REPORT, 99513L, 1L);
            try (var permissions = mockStatic(StpUtil.class)) {
                permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
                var result = readiness.inspect(home);
                assertThat(result.reports()).extracting(item -> item.key()).containsExactlyInAnyOrder(AMOUNT, COUNT);
                assertThat(result.items()).noneMatch(item -> "BLOCK".equals(item.status()))
                        .filteredOn(item -> "首页卡片".equals(item.check())).hasSize(2);
                assertThat(readiness.inspect(report).items()).noneMatch(item -> "BLOCK".equals(item.status()));
                assertThat(readiness.inspect(drill).items()).anyMatch(item -> "BLOCK".equals(item.status()) && "打开源单".equals(item.check()));
                jdbc.update("UPDATE t_sys_menu SET enabled=false WHERE component = ?", AMOUNT.replace('.', '/'));
                assertThat(readiness.inspect(report).items()).anyMatch(item -> "BLOCK".equals(item.status()) && "菜单入口".equals(item.check()));
                assertThat(readiness.inspect(home).items()).noneMatch(item -> "BLOCK".equals(item.status()));
                var denied = new BillFieldAccessForm.Grant("expenseCosts_amount", List.of(), List.of());
                context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(BILL, 1, 0, List.of(denied)));
                assertThat(readiness.inspect(home).items())
                        .anyMatch(item -> "BLOCK".equals(item.status()) && "合计字段".equals(item.check()) && BILL.equals(item.code()))
                        .anyMatch(item -> "BLOCK".equals(item.status()) && "首页卡片".equals(item.check()) && AMOUNT.equals(item.code()))
                        .anyMatch(item -> "PASS".equals(item.status()) && "首页卡片".equals(item.check()) && COUNT.equals(item.code()));
                jdbc.update("DELETE FROM t_sys_role_perms WHERE role_id=99515 AND permission_id=(SELECT id FROM t_sys_permission WHERE number=?)", COUNT_READ);
                assertThat(readiness.inspect(home).items()).anyMatch(item -> "BLOCK".equals(item.status()) && "报表查询".equals(item.check()) && COUNT.equals(item.code()));
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_lab_expense", Integer.class)).isZero();
                assertThat(user.getUserId()).isEqualTo(1L);
            }
        });
    }

    private static void assertAmountHidden(ReportQueryService runtime, List<HomeLayout.Card> visible) {
        assertThat(runtime.home(APPLICATION).cards()).isEqualTo(visible);
        assertThatThrownBy(() -> runtime.query(QUERY)).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode()));
        assertThatThrownBy(() -> runtime.details(details())).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode()));
    }

    private static ReportDetailsForm details() {
        var form = new ReportDetailsForm();
        form.setReportKey(AMOUNT);
        form.setVersion(1);
        form.setStartDate(DAY);
        form.setEndDate(DAY);
        form.setGroupKey("A");
        form.setPageSize(1);
        return form;
    }

    private String expenseModel() throws IOException {
        String sample = Files.readString(Path.of("docs", "office", "expense.bill.json"))
                .replace(TARGET, BILL).replace("t_demo_expense", "t_demo_lab_expense");
        var document = json.readTree(sample);
        ((ObjectNode) document.required("definition").required("listView")).put("detailId", "expenseCosts");
        return document.toString();
    }

    private static ReportDefinition amount(String grouping) {
        return new ReportDefinition(AMOUNT, "报销金额", BILL, 1, "expenseHead_actualAmount", "DECIMAL", 2, "元", grouping, List.of(), "MONTH");
    }

    private ReportDesignVO publishApplication(String model) {
        var form = new AppSaveForm();
        form.setNumber("expense_lab");
        form.setName("报销统计验证");
        form.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='demo'", Long.class));
        var apps = context.getBean(AppDevelopmentService.class);
        long app = apps.create(form, null);
        publishDesign(model, false);
        var design = context.getBean(ReportDesignService.class);
        var source = design.reportCatalog(APPLICATION).sources().getFirst();
        assertThat(source.objectKey()).isEqualTo(BILL);
        assertThat(source.fields()).extracting(item -> item.id()).contains("expenseHead_actualAmount").doesNotContain("expenseCosts_amount");
        var report = publish(design, amount("STATUS"));
        publish(design, new ReportDefinition(COUNT, "报销单数", BILL, 1, null, null, null, null, "STATUS", List.of(), "MONTH"));
        var draft = design.saveHomeLayout(new ReportForms.SaveHome(APP, 0, HOME));
        design.publishHomeLayout(new ReportForms.PublishHome(APP, draft.version()));
        assertThat(context.getBean(ReportQueryService.class).home(APPLICATION).cards()).isEmpty();

        var workspace = context.getBean(WorkspaceCatalogService.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            var menus = workspace.menus(APP);
            assertThat(menus.live()).hasSize(3).noneMatch(WorkspaceMenuForm::enabled);
            assertThat(menus.features()).extracting(item -> item.getReportKey()).contains(AMOUNT, COUNT);
            var enabled = menus.live().stream().map(item -> new WorkspaceMenuForm(item.menu(), item.parentNumber(), true)).toList();
            workspace.saveMenus(new WorkspaceMenusSaveForm(APP, menus.baseline(), null, null, enabled));
            var pending = workspace.menus(APP);
            workspace.applyMenus(new WorkspaceMenusCommandForm(APP, pending.id(), pending.version()));
        }
        apps.activate(app);
        return report;
    }

    private static ReportDesignVO publish(ReportDesignService service, ReportDefinition definition) {
        var draft = service.saveReport(new ReportForms.Save(null, null, definition, null));
        return service.publishReport(new ReportForms.Publish(APP, draft.id(), draft.version()));
    }

    private long save(long userId, String... amounts) {
        when(user.getUserId()).thenReturn(userId);
        var values = new LinkedHashMap<String, Object>(Map.of("departure", "上海", "destination", "杭州", "reason", "出差报销",
                "startDate", DAY.toString(), "endDate", DAY.toString(), "sourceNumber", "", "estimatedAmount", "130", "vouchers", List.of("TICKET")));
        values.put("department", null);
        var rows = Arrays.stream(amounts).map(amount -> new BillSaveForm.Row(null, Map.of(
                "item", "差旅费", "costItem", "541100000000000021", "amount", amount, "notes", "高铁"))).toList();
        var command = new BillSaveForm(BILL, 1, 1L, null, null, DAY, values, Map.of("costs", rows), UUID.randomUUID());
        String id = context.getBean(BillRuntimeService.class).save(command);
        when(user.getUserId()).thenReturn(1L);
        return Long.parseLong(id);
    }
}
