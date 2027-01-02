package sm.domain.demo.procurement.purchaserequisition.service;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.development.appsolution.model.form.SolutionApproveForm;
import sm.domain.sys.development.appsolution.model.form.SolutionCandidateInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.SolutionCandidateService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.service.WorkspaceReadinessService;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm.Part;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.domain.sys.development.billprint.model.form.PrintForms;
import sm.domain.sys.development.billprint.service.PrintDesignService;
import sm.domain.sys.development.billprint.service.PrintService;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.service.ReportDesignService;
import sm.domain.sys.development.report.service.ReportQueryService;
import sm.system.exception.BizException;
import sm.system.storage.FileStoragePurpose;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.system.workflow.WorkflowDelivery;
import sm.system.workflow.WorkflowInstallation;
import sm.system.workflow.WorkflowReview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** 分开回滚来源与目标，只将实际发布的应用方案 ZIP 传递到安装环境。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PurchaseChainPostgresTests extends PurchaseConversionFixture {
    private static final String CODE = PurchaseRequisitionResourceRegistration.RESOURCE_TYPE;
    private static final String ORDER = "demo.procurement.purchase_order";
    private static final String FLOW = "purchaseOrderApproval";

    @Test
    void deliveredVersionsPlanAgainstTheCodeProviderAndRebindTheNewOrderField() throws Exception {
        var first = previewDelivery("1.0.0");
        var second = previewDelivery("1.1.0");
        assertThat(second.lineage()).isEqualTo(first.lineage());
        assertThat(first.items()).allMatch(item -> item.sourceVersion() == 1);
        assertThat(second.items()).extracting(SolutionStepVO::key).containsExactlyInAnyOrderElementsOf(first.items().stream().map(SolutionStepVO::key).toList());
        assertThat(second.items().stream().filter(item -> item.sourceVersion() > 1)).extracting(SolutionStepVO::key)
                .containsExactlyInAnyOrder(ORDER, "createPurchaseOrder", "createPurchaseReceipt", "demo.procurement.order_progress",
                        "demo.procurement.schedule_progress", "demo.procurement.order_print", "demo.procurement.progress_print");
        var order = second.definitions().stream().filter(node -> ORDER.equals(node.required("objectKey").asString())).findFirst().orElseThrow();
        assertThat(order.at("/entities/0/fields").values()).filteredOn(field -> "head_deliveryNote".equals(field.path("id").asString())).singleElement()
                .satisfies(field -> {
                    assertThat(field.required("column").asString()).isEqualTo("delivery_note");
                    assertThat(field.required("required").asBoolean()).isFalse();
                });
    }

    private SolutionPlanVO previewDelivery(String release) throws Exception {
        var path = Path.of("docs", "procurement", "purchase_chain-" + release + ".zip");
        var content = Base64.getEncoder().encodeToString(Files.readAllBytes(path));
        var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        // 采购申请由代码提供，不能落成另一张设计表。此装配没有流程实现，审批包不能降为普通安装。
        assertThat(plan.issues()).singleElement().satisfies(issue -> assertThat(issue).contains("未安装工作流领域"));
        assertThat(plan.release()).isEqualTo(release);
        assertThat(plan.number()).isEqualTo("purchase_chain");
        assertThat(plan.planId()).isEmpty();
        assertThat(plan.items()).hasSize(12).extracting(SolutionStepVO::key).doesNotContain(CODE);
        return plan;
    }

    private String purchasePackage() throws Exception {
        var folder = Path.of("docs", "procurement");
        var supplier = Files.readString(folder.resolve("supplier.bill.json"));
        var material = Files.readString(folder.resolve("material.bill.json"));
        var order = Files.readString(folder.resolve("purchase_order.bill.json"));
        var receipt = Files.readString(folder.resolve("purchase_receipt.bill.json"));
        var first = Files.readString(folder.resolve("requisition-order.conversion.json"));
        var second = Files.readString(folder.resolve("order-receipt.conversion.json"));
        var service = context.getBean(AppSolutionService.class);
        var reportService = context.getBean(ReportDesignService.class);
        var printService = context.getBean(PrintDesignService.class);
        var reports = new java.util.ArrayList<ReportForms.Save>();
        for (String name : List.of("requisition_progress", "order_progress", "schedule_progress", "order_allocations")) {
            reports.add(json.readValue(Files.readString(folder.resolve(name + ".report.json")), ReportForms.Save.class));
        }
        var templates = new java.util.ArrayList<PrintForms.Draft>();
        for (String name : List.of("order_print", "progress_print")) {
            templates.add(json.readValue(Files.readString(folder.resolve(name + ".print.json")), PrintForms.Draft.class));
        }
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign(supplier, false);
            publishDesign(material, false);
            publishDesign(order, true);
            publishDesign(receipt, false);
            publishConversion(first, null);
            publishConversion(second, null);
            for (var request : reports) {
                var report = reportService.saveReport(request);
                reportService.publishReport(new ReportForms.Publish("demo.procurement", report.id(), report.version()));
            }
            for (var request : templates) {
                var template = printService.save(request);
                printService.publish(new PrintForms.Publish(request.definition().key(), template.version()));
            }
            var reportKeys = reports.stream().map(item -> item.definition().reportKey()).toList();
            var printKeys = templates.stream().map(item -> item.definition().key()).toList();
            var objects = List.of("demo.procurement.supplier", "demo.procurement.material", ORDER, "demo.procurement.purchase_receipt");
            var conversions = List.of("createPurchaseOrder", "createPurchaseReceipt");
            var saved = service.save(new SolutionSaveForm(null, null, "purchase_chain", "采购订单与分批入库", "demo.procurement",
                    objects, conversions, List.of(new SolutionFlowForm(FLOW, 1)), null, reportKeys, printKeys));
            var versions = new LinkedHashMap<String, Integer>();
            objects.forEach(key -> versions.put("BILL:" + key, 1));
            conversions.forEach(key -> versions.put("RULE:" + key, 1));
            versions.put("FLOW:" + FLOW, 1);
            reportKeys.forEach(key -> versions.put("REPORT:" + key, 1));
            printKeys.forEach(key -> versions.put("PRINT:" + key, 1));
            service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "", versions));
            return Base64.getEncoder().encodeToString(service.download(new SolutionDownloadForm(saved.id(), "1.0.0")).content());
        });
    }

    /** 演示领域不依赖流程实现，只有流程本身的发布版、审核与安装结果使用可选领域接口的替身。 */
    private void registerApproval() {
        String name = "采购订单审批";
        var provider = mock(WorkflowDelivery.class);
        context.getBeanFactory().registerSingleton("delivery", provider);
        var review = mock(WorkflowReview.class);
        context.getBeanFactory().registerSingleton("review", review);
        var installation = mock(WorkflowInstallation.class);
        context.getBeanFactory().registerSingleton("installation", installation);
        var option = new WorkflowDelivery.Option(FLOW, name, 1, ORDER, List.of());
        when(provider.catalog(any())).thenReturn(List.of(option));
        when(provider.export(anyString(), org.mockito.ArgumentMatchers.anyInt(), any())).thenReturn("{}");
        var flow = new WorkflowReview.Flow(FLOW, ORDER, true, "{}", List.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of());
        var plan = new WorkflowInstallation.Plan(FLOW, name, ORDER, "{}", 0, 1, "{}");
        when(review.assess(any(), any(), any(), any(), any())).thenReturn(new WorkflowReview.Assessment(List.of(flow), List.of(), List.of(), Map.of(), Map.of(),
                List.of(), List.of(), List.of(), List.of(), "采购审批", List.of(plan)));
        when(installation.install(any(), any())).thenReturn(List.of(new WorkflowInstallation.Installed(FLOW, 1, "a".repeat(64), List.of())));
        when(workflow.submit(any())).thenReturn(961L);
    }

    private void install(String content) {
        var service = context.getBean(SolutionCandidateService.class);
        var settings = new WorkflowReview.Settings(List.of(), List.of(), List.of(), List.of());
        var saved = service.saveCandidate(new SolutionReviewForm(null, null, content, settings));
        assertThat(saved.issues()).isEmpty();
        var approved = service.approveCandidate(new SolutionApproveForm(saved.candidate().id(), saved.candidate().version(), saved.reviewId()));
        var command = new SolutionCandidateInstallForm(approved.candidate().id(), approved.candidate().version(), approved.reviewId(), UUID.randomUUID().toString());
        var installed = context.getBean(SolutionInstallService.class).installCandidate(command);
        assertThat(installed.status()).as(installed.message()).isEqualTo("SUCCESS");
        assertThat(installed.items()).extracting(item -> item.key()).containsExactlyInAnyOrder("demo.procurement.supplier", "demo.procurement.material",
                ORDER, "demo.procurement.purchase_receipt", "createPurchaseOrder", "createPurchaseReceipt", FLOW,
                "demo.procurement.requisition_progress", "demo.procurement.order_progress", "demo.procurement.schedule_progress", "demo.procurement.order_allocations",
                "demo.procurement.order_print", "demo.procurement.progress_print");
    }

    private long rule(String number) {
        return jdbc.queryForObject("SELECT id FROM t_sys_bill_conversion WHERE number=?", Long.class, number);
    }

    @Test
    void installedChainChecksCommandsDownstreamAndIndependentOutputsWithoutRunningBusinessActions() throws Exception {
        registerApproval();
        try (var login = mockStatic(StpUtil.class)) {
            login.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            var content = purchasePackage();
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                install(content);
                var service = context.getBean(WorkspaceReadinessService.class);
                var app = "demo.procurement";
                var progress = app + ".order_progress";
                var receipt = app + ".purchase_receipt";
                // 授权和字段管控只在接收环境建立，检查人始终使用自己的登录上下文。
                jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (99611,'purchase_verify','采购复核','purchase_verify','')");
                jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary) VALUES (99612,99611,1,'采购',true)");
                jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (99613,'采购复核','purchase_verify')");
                jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (99614,99611,1,99613)");
                jdbc.update("""
                        INSERT INTO t_sys_role_perms(id,role_id,permission_id)
                        SELECT 99620+row_number() OVER(ORDER BY id),99613,id FROM t_sys_permission
                        WHERE number IN ('demo:procurement:purchase_order:listPage','demo:procurement:purchase_order:detail','demo:procurement:purchase_order:save',
                                         'demo:procurement:purchase_receipt:listPage','demo:procurement:purchase_receipt:detail','demo:procurement:order_progress:query')
                        """);
                var manual = service.inspect(new WorkspaceReadinessForm(app, CODE, Scenario.MANUAL, 99611L, 1L, "createPurchaseOrder"));
                assertThat(manual.checkedAt()).isNotNull();
                assertThat(manual.tasks()).extracting(item -> item.key()).contains("createPurchaseOrder", "createPurchaseReceipt", "fill_plans",
                        app + ".order_print", app + ".progress_print");
                assertThat(manual.items()).anyMatch(item -> "分配参数".equals(item.check()) && item.path().contains("head_supplier"));
                var command = new WorkspaceReadinessForm(app, ORDER, Scenario.COMMAND, 99611L, 1L, "fill_plans");
                var denied = service.inspect(command);
                assertThat(denied.items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("command_fill_plans"));
                assertThat(denied.items()).anyMatch(item -> "操作服务".equals(item.check()) && item.reason().contains("fillRemaining.v1"));
                jdbc.update("INSERT INTO t_sys_role_perms(id,role_id,permission_id) SELECT 99640,99613,id FROM t_sys_permission WHERE number='demo:procurement:purchase_order:command_fill_plans'");
                assertThat(service.inspect(command).items()).anyMatch(item -> "PASS".equals(item.status()) && "命令授权".equals(item.check()));

                var report = new WorkspaceReadinessForm(app, progress, Scenario.REPORT, 99611L, 1L);
                var export = new WorkspaceReadinessForm(app, progress, Scenario.REPORT_EXPORT, 99611L, 1L);
                var reportPrint = new WorkspaceReadinessForm(app, progress, Scenario.REPORT_PRINT, 99611L, 1L, app + ".progress_print");
                var billPrint = new WorkspaceReadinessForm(app, ORDER, Scenario.BILL_PRINT, 99611L, 1L, app + ".order_print");
                var query = service.inspect(report);
                assertThat(query.items()).anyMatch(item -> "PASS".equals(item.status()) && "下游计量".equals(item.check()) && receipt.equals(item.code()));
                assertThat(query.items()).noneMatch(item -> item.reason().contains("export") || item.reason().contains("print") || "文件中心".equals(item.check()));
                assertThat(service.inspect(export).items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("export"))
                        .noneMatch(item -> "当前实例字体".equals(item.check()));
                assertThat(service.inspect(reportPrint).items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("print"))
                        .anyMatch(item -> "打印模板".equals(item.check()) && "PASS".equals(item.status()));
                assertThat(service.inspect(billPrint).items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.reason().contains("print"))
                        .anyMatch(item -> "打印模板".equals(item.check()) && "PASS".equals(item.status()));
                jdbc.update("INSERT INTO t_sys_bill_field_access(object_key,field_id,writable) VALUES (?,'item_quantity',false),(?,'head_supplier',false)", receipt, ORDER);
                assertThat(service.inspect(export).items()).anyMatch(item -> "BLOCK".equals(item.status()) && "下游计量".equals(item.check()) && item.path().contains("item_quantity"));
                assertThat(service.inspect(billPrint).items()).anyMatch(item -> "BLOCK".equals(item.status()) && item.path() != null && item.path().contains("二维码"));
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_purchase_order", Integer.class)).isZero();
                assertThat(user.getUserId()).isEqualTo(1L);
            });
        }
    }

    @Test
    void purchaseExamplesCreatePlansAndReceiveFromTheSelectedParent() throws Exception {
        registerApproval();
        try (var login = mockStatic(StpUtil.class)) {
            login.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            var content = purchasePackage();
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                install(content);
                var runtime = context.getBean(BillRuntimeService.class);
                var gateway = context.getBean(BillObjectGateway.class);
                String orderKey = "demo.procurement.purchase_order";
                var company = runtime.save(new BillSaveForm("demo.procurement.supplier", 1, 1L, null, null, null,
                        Map.of("name", "金属零件厂", "shortName", "零件厂"), Map.of(), UUID.randomUUID(), "SUP001", null));
                var date = LocalDate.of(2030, 4, 2);
                var request = new PurchaseRequisitionSubmitForm();
                request.setExpectedOrgId(1L);
                request.setBizDate(date);
                request.setSubject("车间补料");
                request.setEntries(List.of(requested("螺母", "10", date.plusDays(2)), requested("螺栓", "5", date.plusDays(4))));
                long source = context.getBean(PurchaseRequisitionTxService.class).submit(request);
                var input = gateway.read(CODE, 1, source);
                var parts = input.entries().get("items").stream().map(row -> new Part(source, input.header().version(), row.id(), row.data().values().get("quantity").toString(),
                        Map.of("head_supplier", company), null)).toList();
                long orderId = groupPush(CODE, rule("createPurchaseOrder"), date, parts);
                var draft = gateway.read(orderKey, 1, orderId);
                assertThat(draft.entries().get("items")).hasSize(2);
                assertThat(draft.entries().get("schedules")).isEmpty();
                runtime.execute(new BillExecuteForm(orderKey, 1, 1L, orderId, draft.header().version(), "fill_plans"));
                var withPlans = gateway.read(orderKey, 1, orderId);
                var schedules = withPlans.entries().get("schedules");
                assertThat(schedules).hasSize(2);
                var wanted = withPlans.entries().get("items").stream().filter(row -> "螺栓".equals(row.data().values().get("materialName"))).findFirst().orElseThrow();
                var plan = schedules.stream().filter(row -> row.parentRowId().equals(wanted.id())).findFirst().orElseThrow();
                var rows = new LinkedHashMap<String, List<BillSaveForm.Row>>();
                withPlans.entries().forEach((key, values) -> rows.put(key, ("schedules".equals(key) ? values.reversed() : values).stream()
                        .map(row -> new BillSaveForm.Row(row.id(), row.data().values(), null, null, row.parentRowId(), null)).toList()));
                runtime.submit(new BillSaveForm(orderKey, 1, 1L, orderId, withPlans.header().version(), date,
                        withPlans.head().values(), rows, UUID.randomUUID()));
                var provider = context.getBean(WorkflowBusinessCatalog.class).find(orderKey).orElseThrow();
                provider.completed(orderId, 961L, WorkflowBusiness.Outcome.APPROVED);
                var approved = gateway.read(orderKey, 1, orderId);
                assertThat(approved.header().billStatus()).isEqualTo("C");
                var selected = new Part(orderId, approved.header().version(), plan.id(), "2.000001", Map.of(), null);
                long receiptId = groupPush(orderKey, rule("createPurchaseReceipt"), date, List.of(selected));
                var received = gateway.read("demo.procurement.purchase_receipt", 1, receiptId);
                assertThat(received.entries().get("items")).singleElement().satisfies(item -> {
                    var values = item.data().values();
                    assertThat(values).containsEntry("materialName", "螺栓").containsEntry("unit", "件").containsEntry("deliveryDate", date.plusDays(4).toString());
                    assertThat(new BigDecimal(values.get("quantity").toString())).isEqualByComparingTo("2.000001");
                });
                var reports = context.getBean(ReportQueryService.class);
                var query = new ReportForms.Query("demo.procurement.order_progress", date, date, null);
                var before = reports.query(query);
                assertThat(before.table().rows()).hasSize(2);
                var totals = before.table().subtotals().getFirst().totals();
                assertThat(new BigDecimal(totals.get("$effective"))).isZero();
                assertThat(new BigDecimal(totals.get("$occupied"))).isEqualByComparingTo("2.000001");
                var receiptRows = received.entries().get("items").stream()
                        .map(row -> new BillSaveForm.Row(row.id(), row.data().values(), null, null, null, null)).toList();
                runtime.submit(new BillSaveForm("demo.procurement.purchase_receipt", 1, 1L, receiptId, received.header().version(), date,
                        received.head().values(), Map.of("items", receiptRows), UUID.randomUUID()));
                var command = new ReportForms.Output(query, 1);
                var table = reports.forExport(command).table();
                assertThat(reports.forPrint(command).table()).isEqualTo(table);
                var after = table.subtotals().getFirst();
                assertThat(after.unit()).isEqualTo("件");
                assertThat(new BigDecimal(after.totals().get("$planned"))).isEqualByComparingTo("15");
                assertThat(new BigDecimal(after.totals().get("$effective"))).isEqualByComparingTo("2.000001");
                assertThat(new BigDecimal(after.totals().get("$pending"))).isEqualByComparingTo("12.999999");
                for (String code : List.of("order_allocations", "requisition_progress", "schedule_progress")) {
                    assertThat(reports.query(new ReportForms.Query("demo.procurement." + code, date, date, null)).table().rows()).hasSize(2);
                }
                var printing = context.getBean(PrintService.class);
                assertThat(printing.choices(new PrintForms.Source(ORDER, 1, "BILL"))).singleElement().satisfies(item -> assertThat(item.preferred()).isTrue());
                verifyOutputs(printing, command, orderId);
                // 查询和各输出动作分别核权，只有报表查询权也不可领取制品。
                when(user.isAdministrator()).thenReturn(false);
                assertThatThrownBy(() -> reports.forExport(command)).isInstanceOf(BizException.class).hasMessageContaining("输出权限");
                assertThatThrownBy(() -> reports.forPrint(command)).isInstanceOf(BizException.class).hasMessageContaining("输出权限");
                assertThatThrownBy(() -> reports.query(query)).isInstanceOf(BizException.class).hasMessageContaining("查询权限");
            });
        }
    }

    /** 只在文件写入边界截获二进制，数据库制品和下载条件仍以真实外键、组织、版本及快照复核。 */
    private void verifyOutputs(PrintService printing, ReportForms.Output report, long orderId) {
        var contents = new LinkedHashMap<Long, byte[]>();
        var storage = context.getBean(FileArtifactGateway.class);
        when(storage.create(org.mockito.ArgumentMatchers.eq(FileStoragePurpose.BUSINESS_OUTPUT), anyString(), anyString(), any(), any(), any())).thenAnswer(call -> {
            long id = com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
            byte[] bytes = call.getArgument(3);
            String name = call.getArgument(1);
            String mime = call.getArgument(2);
            var expires = java.time.LocalDateTime.now().plusMinutes(15);
            jdbc.update("""
                INSERT INTO t_sys_file_artifact(id,purpose,owner_user_id,original_name,storage_type,object_key,mime_type,file_size,status,expires_at)
                VALUES (?,'BUSINESS_OUTPUT',1,?,'LOCAL',?,?,?,'ACTIVE',?)
                """, id, name, Long.toString(id), mime, bytes.length, expires);
            contents.put(id, bytes);
            return new FileArtifactReference(id, name, expires);
        });
        var excel = printing.generate(new PrintForms.Output(null, 0, null, report, "XLSX"));
        assertThat(contents.get(excel.id())).startsWith((byte) 'P', (byte) 'K');
        printing.authorize(excel.id());
        var path = System.getProperty("sm.print.testFont", "C:/Windows/Fonts/NotoSansSC-VF.ttf");
        if (Files.isRegularFile(Path.of(path))) {
            for (var request : List.of(new PrintForms.Output("demo.procurement.order_print", 1, List.of(orderId), null, "PDF"),
                    new PrintForms.Output("demo.procurement.progress_print", 1, null, report, "PDF"))) {
                var pdf = printing.generate(request);
                assertThat(contents.get(pdf.id())).startsWith((byte) '%', (byte) 'P', (byte) 'D', (byte) 'F');
                printing.authorize(pdf.id());
            }
        }
        when(user.getOrgId()).thenReturn(2L);
        assertThatThrownBy(() -> printing.authorize(excel.id())).isInstanceOf(BizException.class).hasMessageContaining("组织");
        when(user.getOrgId()).thenReturn(1L);
    }

    private long groupPush(String source, long rule, LocalDate date, List<Part> parts) {
        var push = context.getBean(BillPushService.class);
        var request = UUID.randomUUID().toString();
        var preview = push.batch(new PushBatchForm(source, 1, rule, 1, date, request, null, null, parts, null));
        assertThat(preview.groups()).hasSize(1);
        var command = new PushBatchForm(source, 1, rule, 1, date, request, null, null, parts, preview.confirmation());
        var result = push.batch(command);
        assertThat(push.batch(command).receipts()).singleElement().satisfies(receipt -> {
            assertThat(receipt.replayed()).isTrue();
            assertThat(receipt.id()).isEqualTo(result.receipts().getFirst().id());
        });
        return result.receipts().getFirst().id();
    }

    private static PurchaseRequisitionEntryForm requested(String material, String quantity, LocalDate requiredDate) {
        var row = new PurchaseRequisitionEntryForm();
        row.setMaterialName(material);
        row.setUnit("件");
        row.setQuantity(new BigDecimal(quantity));
        row.setRequiredDate(requiredDate);
        return row;
    }

}
