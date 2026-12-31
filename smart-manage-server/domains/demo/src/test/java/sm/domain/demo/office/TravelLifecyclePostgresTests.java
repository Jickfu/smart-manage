package sm.domain.demo.office;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.base.app.model.form.AppSaveForm;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceInitializationForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusCommandForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenusSaveForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceInitializationVO.Dataset;
import sm.domain.sys.development.appworkspace.service.WorkspaceCatalogService;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.domain.sys.development.appworkspace.service.WorkspaceInitializationService;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.test.AttachmentFixture;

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

    private long createApplication() {
        var form = new AppSaveForm();
        form.setNumber("trip_lab");
        form.setName("差旅独立验证");
        form.setDomainId(jdbc.queryForObject("SELECT id FROM t_sys_domain WHERE number='demo'", Long.class));
        var app = context.getBean(AppDevelopmentService.class).create(form, null);
        assertThat(context.getBean(WorkspaceGroupService.class).catalog()).anyMatch(item -> item.id() == app && item.managed() && !item.enabled() && !item.launched());
        return app;
    }

    private long buildApplication(boolean workflowEnabled) {
        long app = createApplication();
        publishDesign(sample("project_category.bill.json"), false);
        publishDesign(sample("travel_project.bill.json"), false);
        publishDesign(sample("travel.bill.json"), workflowEnabled);
        publishDesign(sample("expense.bill.json"), false);
        publishConversion(sample("travel-expense.conversion.json"), null);
        return app;
    }

    /** 应用目录、四个对象和转换规则一起交付。发布第二版时变更申请单前缀，计数器不随包转移。 */
    private List<String> packagedApplications() {
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            createApplication();
            var category = (ObjectNode) json.readTree(sample("project_category.bill.json"));
            var categoryModel = (ObjectNode) category.required("definition");
            categoryModel.putObject("numbering").put("source", "MANAGED").put("scopeType", "GLOBAL").put("resetPeriod", "NEVER")
                    .put("startValue", 1).putArray("segments").addObject().put("sort", 1).put("segmentType", "SEQUENCE").put("length", 4);
            publishDesign(category.toString(), false);
            publishDesign(sample("travel_project.bill.json"), false);
            var source = (ObjectNode) json.readTree(sample("travel.bill.json"));
            var model = (ObjectNode) source.required("definition");
            var segments = model.putObject("numbering").put("source", "MANAGED").put("scopeType", "ORG")
                    .put("resetPeriod", "MONTH").put("startValue", 1).putArray("segments");
            var prefix = segments.addObject().put("sort", 1).put("segmentType", "FIXED").put("value", "CCSQ");
            segments.addObject().put("sort", 2).put("segmentType", "DATE").put("value", "bill.bizDate").put("format", "yyyyMM");
            segments.addObject().put("sort", 3).put("segmentType", "SEQUENCE").put("length", 6);
            model.putObject("attachments").put("title", "出差材料").put("collapsed", false).put("requiredOnSubmit", false)
                    .put("maxCount", 3).put("showUploader", true).put("showTime", true).put("allowRemark", true);
            model.putObject("dataPolicy").put("selfField", "travelHead_applicantId").putArray("actions").add("read").add("save");
            publishDesign(source.toString(), false);
            publishDesign(sample("expense.bill.json"), false);
            var conversion = json.readTree(sample("travel-expense.conversion.json"));
            var publishedRule = publishConversion(conversion.toString(), null);
            enableMenus();

            var service = context.getBean(AppSolutionService.class);
            var members = List.of(APPLICATION + ".project_category", APPLICATION + ".travel_project", TRAVEL, EXPENSE);
            var saved = service.save(new SolutionSaveForm(null, null, "trip_lab_package", "差旅独立验证", APPLICATION, members, List.of("labExpense"), List.of()));
            var versions = new java.util.LinkedHashMap<String, Integer>();
            members.forEach(key -> versions.put("BILL:" + key, 1));
            versions.put("RULE:labExpense", 1);
            service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "交付差旅应用", versions, saved.directory().digest()));

            prefix.put("value", "TR");
            var designs = context.getBean(BillDesignService.class);
            var existing = designs.detail(new BillDesignForm(TRAVEL, null, null));
            var changed = designs.save(new BillDesignForm(TRAVEL, existing.version(), json.treeToValue(model, BillDefinitionForm.class)));
            designs.publish(new BillDesignForm(TRAVEL, changed.version(), null));
            ((ObjectNode) conversion.at("/rule/source")).put("version", 2);
            publishConversion(conversion.toString(), publishedRule);
            versions.put("BILL:" + TRAVEL, 2);
            versions.put("RULE:labExpense", 2);
            var latest = service.detail(new SolutionIdForm(saved.id()));
            service.publish(new SolutionPublishForm(saved.id(), latest.version(), "1.1.0", "调整编号前缀", versions, latest.directory().digest()));
            return List.of("1.0.0", "1.1.0").stream().map(version -> Base64.getEncoder().encodeToString(
                    service.download(new SolutionDownloadForm(saved.id(), version)).content())).toList();
        });
    }

    private void install(String content, String expected) {
        var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        assertThat(plan.issues()).isEmpty();
        var request = new SolutionInstallForm(content, plan.planId(), UUID.randomUUID().toString(), plan.directory().create());
        var result = context.getBean(SolutionInstallService.class).install(request);
        assertThat(result.status()).as(result.message()).isEqualTo(expected);
    }

    private String createProject(BillRuntimeService runtime, String category) {
        return runtime.save(new BillSaveForm(APPLICATION + ".travel_project", 1, 1L, null, null, null,
                Map.of("name", "杭州交付", "category", category, "limitAmount", "6000.00"), Map.of(), null, "HZ", null));
    }

    private BillSaveForm application(int version, String project, Long attachment) {
        var draft = travelDraft(LocalDate.of(2030, 5, 1), Map.of("project", project));
        var rows = draft.entries().get("costs").stream().map(values -> new BillSaveForm.Row(null, values)).toList();
        return new BillSaveForm(TRAVEL, version, 1L, null, null, draft.bizDate(), draft.values(), Map.of("costs", rows),
                UUID.randomUUID(), null, null, attachment == null ? null : List.of(attachment), attachment == null ? null : Map.of(attachment, "session-" + attachment));
    }

    @Test
    void packageUpgradePreservesLocalNumbersAttachmentsAndScopeActions() {
        var packages = packagedApplications();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app WHERE number='trip_lab'", Integer.class)).isZero();
            install(packages.getFirst(), "SUCCESS");
            long appId = jdbc.queryForObject("SELECT id FROM t_sys_app WHERE number='trip_lab'", Long.class);
            context.getBean(AppDevelopmentService.class).activate(appId);
            var resources = context.getBean(BusinessResourceRegistry.class);
            assertThat(resources.dataScopeActions(TRAVEL)).containsExactlyInAnyOrder("READ", "SAVE");
            var runtime = context.getBean(BillRuntimeService.class);
            String category = APPLICATION + ".project_category";
            String master = runtime.save(new BillSaveForm(category, 1, 1L, null, null, null, Map.of("name", "项目"), Map.of(), UUID.randomUUID()));
            assertThat(runtime.detail(new BillCommandForm(category, 1, Long.valueOf(master), null)).number()).isEqualTo("0001");
            var project = createProject(runtime, master);
            long attachment = 945921029L;
            AttachmentFixture.upload(jdbc, TRAVEL, attachment, "出差说明.pdf", "交通");
            var command = application(1, project, attachment);
            var id = Long.valueOf(runtime.save(command));
            assertThat(runtime.save(command)).isEqualTo(id.toString());
            assertThat(runtime.detail(new BillCommandForm(TRAVEL, 1, id, null)).number()).isEqualTo("CCSQ203005000001");
            install(packages.getFirst(), "UNCHANGED");
            install(packages.getLast(), "SUCCESS");
            var previous = runtime.detail(new BillCommandForm(TRAVEL, 2, id, null));
            assertThat(previous.number()).isEqualTo("CCSQ203005000001");
            assertThat(previous.attachments()).singleElement().satisfies(item -> assertThat(item.getId()).isEqualTo(attachment));
            assertThat(resources.dataScopeActions(TRAVEL)).containsExactlyInAnyOrder("READ", "SAVE");
            var next = runtime.submit(application(2, project, null));
            assertThat(runtime.detail(new BillCommandForm(TRAVEL, 2, Long.valueOf(next), null)).number()).isEqualTo("TR203005000002");
        });
    }

    private MockMultipartFile workbook(List<String> headers, List<List<String>> rows) {
        byte[] bytes = context.getBean(ExcelWorkbookService.class).write("数据", headers, rows);
        return new MockMultipartFile("file", "资料.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
    }

    @Test
    void applicationInitializationPreservesLocalRecordsAndResolvesCategoryCodes() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long app = buildApplication(false);
            var service = context.getBean(WorkspaceInitializationService.class);
            String categoryKey = APPLICATION + ".project_category";
            String projectKey = APPLICATION + ".travel_project";
            var categories = workbook(List.of("编码", "上级编码", "名称"), List.of(List.of("EAST", "ROOT", "华东实施"), List.of("ROOT", "", "客户交付")));
            var projects = workbook(List.of("编码", "名称", "项目分类", "费用上限"), List.of(List.of("HZ", "杭州交付", "EAST", "6000.00")));
            var category = new WorkspaceInitializationForm(APPLICATION, categoryKey, 1, 1, UUID.randomUUID());
            var project = new WorkspaceInitializationForm(APPLICATION, projectKey, 1, 1, UUID.randomUUID());
            try (var permissions = mockStatic(StpUtil.class)) {
                permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.LIST)).thenReturn(true);
                permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.DETAIL)).thenReturn(true);
                var plan = service.plan(APPLICATION);
                assertThat(plan.enabled()).isFalse();
                assertThat(plan.datasets()).extracting(Dataset::objectKey).containsExactly(categoryKey, projectKey);
                assertThat(plan.datasets()).noneMatch(Dataset::populated);
                assertThat(plan.datasets().getLast().dependencies()).containsExactly(categoryKey);
            }
            enableMenus();
            context.getBean(AppDevelopmentService.class).activate(app);
            try (var permissions = mockStatic(StpUtil.class)) {
                permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.LIST)).thenReturn(true);
                permissions.when(() -> StpUtil.hasPermission(BillDesignPermission.DETAIL)).thenReturn(true);
                var readiness = context.getBean(BillReadinessService.class);
                var info = readiness.inspect(TRAVEL);
                assertThat(readiness.checkInputs(info, 1L, null, false, true)).anyMatch(item -> item.reason().contains(projectKey));
                assertThat(service.preview(category, categories).failed()).isZero();
                assertThat(service.plan(APPLICATION).datasets()).noneMatch(Dataset::populated);
                var saved = service.initialize(category, categories);
                assertThat(saved.success()).isEqualTo(2);
                assertThat(service.initialize(category, categories)).isEqualTo(saved);
                assertThat(service.preview(project, projects).failed()).isZero();
                assertThat(service.initialize(project, projects).success()).isOne();
                var repeat = new WorkspaceInitializationForm(APPLICATION, projectKey, 1, 1, UUID.randomUUID());
                assertThat(service.initialize(repeat, projects).warnings()).isNotEmpty();
                assertThat(service.plan(APPLICATION).datasets()).allMatch(Dataset::populated);
                assertThat(readiness.checkInputs(info, 1L, null, false, true)).noneMatch(item -> item.reason().contains(projectKey));
                assertThat(readiness.checkInputs(info, 2L, null, false, true)).anyMatch(item -> item.reason().contains(projectKey));
                var conflict = workbook(List.of("编码", "名称", "项目分类", "费用上限"), List.of(List.of("HZ", "杭州交付", "EAST", "9000")));
                assertThat(service.preview(repeat, conflict).failed()).isOne();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_lab_travel_project WHERE number='HZ' AND limit_amount=6000", Integer.class)).isOne();
                var wrongOrg = new WorkspaceInitializationForm(APPLICATION, projectKey, 1, 2, UUID.randomUUID());
                assertThatThrownBy(() -> service.initialize(wrongOrg, projects)).isInstanceOf(BizException.class).hasMessageContaining("组织");
                var wrongVersion = new WorkspaceInitializationForm(APPLICATION, projectKey, 2, 1, UUID.randomUUID());
                assertThatThrownBy(() -> service.initialize(wrongVersion, projects)).isInstanceOf(BizException.class).hasMessageContaining("版本");
            }
        });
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
            var project = createProject(runtime, category);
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
