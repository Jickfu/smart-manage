package sm.domain.demo.repair;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;

import sm.domain.demo.DemoSolutionFixture;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.FieldOption;
import sm.system.workflow.WorkflowBusiness.InputKind;
import sm.system.workflow.WorkflowBusinessCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class RepairSolutionPostgresTests extends DemoSolutionFixture {
    private static final String APPLICATION = "demo.repair";
    private static final String EQUIPMENT = APPLICATION + ".equipment";
    private static final String REQUEST = APPLICATION + ".request";
    private static final String ORDER = APPLICATION + ".work_order";
    private static final String REPORT = APPLICATION + ".maintenance_cost";
    private static final String RULE = "createRepairOrder";
    private static final Path SAMPLES = Path.of("docs", "repair");
    private List<String> definitions;
    private String conversion;

    @BeforeEach
    void loadSamples() throws IOException {
        definitions = List.of(Files.readString(SAMPLES.resolve("equipment.bill.json")),
                Files.readString(SAMPLES.resolve("request.bill.json")), Files.readString(SAMPLES.resolve("work_order.bill.json")));
        conversion = Files.readString(SAMPLES.resolve("request-work-order.conversion.json"));
    }

    @Test
    void deliveredRepairVersionsShareTheUpgradePathAndOnlyExtendTheResult() throws IOException {
        var first = preview("1.0.0");
        var next = preview("1.1.0");
        assertThat(next.lineage()).isEqualTo(first.lineage());
        var originals = definitions.stream().map(sample -> json.treeToValue(json.readTree(sample).required("definition"), BillDefinitionForm.class)).toList();
        assertThat(first.definitions().stream().map(node -> json.treeToValue(node, BillDefinitionForm.class)).toList()).containsExactlyInAnyOrderElementsOf(originals);

        // 比较完整的落地候选，除维修结果长度外，字段身份、取值规则、保护范围和表名均应保持不变。
        var expected = first.definitions().stream().map(JsonNode::deepCopy).toList();
        var order = expected.stream().filter(node -> ORDER.equals(node.required("objectKey").asString())).findFirst().orElseThrow();
        var result = order.at("/entities/0/fields").values().stream().filter(field -> "result".equals(field.required("id").asString())).findFirst().orElseThrow();
        assertThat(result.required("maxLength").intValue()).isEqualTo(500);
        result.asObject().put("maxLength", 800);
        assertThat(next.definitions()).containsExactlyInAnyOrderElementsOf(expected);
        var originalOrder = first.items().stream().filter(item -> ORDER.equals(item.key())).findFirst().orElseThrow();
        assertThat(originalOrder.sourceDigest()).isNotBlank();
        try (var archive = new ZipFile(SAMPLES.resolve("repair_suite-1.1.0.zip").toFile())) {
            var manifest = json.readTree(archive.getInputStream(archive.getEntry("manifest.json")));
            var history = manifest.required("migrations").required(ORDER);
            assertThat(history.required(originalOrder.sourceVersion() - 1).required("digest").asString()).isEqualTo(originalOrder.sourceDigest());
        }
    }

    private SolutionPlanVO preview(String release) throws IOException {
        var path = SAMPLES.resolve("repair_suite-" + release + ".zip");
        var content = Base64.getEncoder().encodeToString(Files.readAllBytes(path));
        var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        // 演示领域不装配工作流实现。平台能完整预检业务资源，但不能签发普通安装计划。
        assertThat(plan.issues()).singleElement().satisfies(issue -> assertThat(issue).contains("未安装工作流领域"));
        assertThat(plan.readOnly()).isTrue();
        assertThat(plan.planId()).isEmpty();
        assertThat(plan.release()).isEqualTo(release);
        assertThat(plan.number()).isEqualTo("repair_suite");
        assertThat(plan.application()).isEqualTo(APPLICATION);
        assertThat(plan.directory().create()).isTrue();
        assertThat(plan.directory().activate()).isTrue();
        assertThat(plan.items()).extracting(SolutionStepVO::key).containsExactlyInAnyOrder(EQUIPMENT, REQUEST, ORDER, RULE, REPORT, APPLICATION);
        var rule = plan.items().stream().filter(item -> RULE.equals(item.key())).findFirst().orElseThrow();
        try (var archive = new ZipFile(path.toFile())) {
            var entries = archive.stream().filter(item -> item.getName().startsWith("flows/")).toList();
            assertThat(entries).hasSize(1);
            var flow = json.readTree(archive.getInputStream(entries.getFirst()));
            assertThat(flow.required("business").asString()).isEqualTo(REQUEST);
            assertThat(flow.required("services").values()).singleElement().satisfies(service -> {
                assertThat(service.required("service").asString()).isEqualTo(REQUEST + ":" + RULE);
                assertThat(service.required("ruleVersion").intValue()).isEqualTo(rule.sourceVersion());
                assertThat(service.at("/output/key").asString()).isEqualTo("work_orderId");
            });
        }
        return plan;
    }

    /** 验证副本关闭审批以触发手工下推，原始样板的审批与投用约束另行验证。 */
    @Test
    void carriesEquipmentSiteAndPushesTheOriginalSecondAcrossMidnight() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long app = createApplication("repair", "设备维修");
            definitions.forEach(sample -> publishDesign(sample, false));
            var rule = publishConversion(conversion, null);
            enableMenus(APPLICATION, definitions.size());
            context.getBean(AppDevelopmentService.class).activate(app);
            var runtime = context.getBean(BillRuntimeService.class);
            var device = runtime.save(new BillSaveForm(EQUIPMENT, 1, 1L, null, null, null,
                    Map.of("name", "注塑机", "site", "三号车间", "maintainedAt", "2030-04-23T16:30"), Map.of(), null, "EQ-01", null));
            var day = LocalDate.of(2030, 5, 1);
            long source = submit(REQUEST, new BillDraft(1L, day, Map.of("equipment", device, "priority", "NORMAL", "estimate", "320",
                    "issue", "  异常停机  ", "urgencyNote", "", "reportedAt", "2030-05-01T23:59:59"), Map.of()));
            var posted = runtime.detail(new BillCommandForm(REQUEST, 1, source, null));
            assertThat(posted.values()).containsEntry("issue", "异常停机").containsEntry("reportedAt", "2030-05-01 23:59:59")
                    .containsEntry("repairSite", "三号车间").containsEntry("maintainedAt", "2030-04-23 16:30:00");
            long deviceId = Long.parseLong(device);
            var record = runtime.detail(new BillCommandForm(EQUIPMENT, 1, deviceId, null));
            runtime.save(new BillSaveForm(EQUIPMENT, 1, 1L, deviceId, record.version(), null,
                    Map.of("name", "注塑机", "site", "四号车间", "maintainedAt", "2030-05-02T06:30"), Map.of(), null, "EQ-01", null));
            var list = new BillListForm();
            list.setObjectKey(REQUEST);
            list.setPublishedVersion(1);
            list.setFilters("""
                    [{"field":"equipment.field:site","operator":"EQ","value":"四号车间"},
                     {"field":"repairSite","operator":"EQ","value":"三号车间"}]
                    """);
            assertThat(runtime.listPage(list).getRecords()).singleElement().satisfies(row -> {
                assertThat(row.id()).isEqualTo(source);
                assertThat(row.values()).containsEntry("repairSite", "三号车间");
                assertThat(row.labels()).containsEntry("equipment.field:site", "四号车间");
            });
            var receipt = context.getBean(BillPushService.class).execute(new PushExecuteForm(REQUEST, source, 1L, posted.version(), day.plusDays(1), rule.id(), 1, UUID.randomUUID().toString()));
            var order = runtime.detail(new BillCommandForm(ORDER, 1, receipt.id(), null));
            assertThat(order.values()).containsEntry("reportedAt", "2030-05-01 23:59:59").containsEntry("equipment", device);
            var values = new HashMap<String, Object>(order.values());
            values.put("result", "修".repeat(501));
            assertThatThrownBy(() -> runtime.save(new BillSaveForm(ORDER, 1, 1L, receipt.id(), order.version(), order.bizDate(), values, Map.of(), null)))
                    .isInstanceOf(BizException.class).hasMessageContaining("维修结果最多填写 500 个字符");
            assertThat(jdbc.queryForObject("""
                    SELECT datetime_precision FROM information_schema.columns
                    WHERE table_schema='public' AND table_name='t_demo_repair_request' AND column_name='reported_at'
                    """, Integer.class)).isZero();
        });
    }

    @Test
    void publishesTheRepairServiceForDesignButCannotLaunchWithoutApproval() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long application = createApplication("repair", "设备维修");
            // 使用真实样板的审批开关，核对三个正式对象的首版身份。
            var designs = context.getBean(BillDesignService.class);
            for (var sample : definitions) {
                var definition = json.readTree(sample).required("definition");
                publishDesign(sample, definition.path("workflowEnabled").asBoolean(false));
            }
            for (var key : List.of(EQUIPMENT, REQUEST, ORDER)) {
                assertThat(designs.detail(new BillDesignForm(key, null, null)).publishedVersion()).isOne();
            }
            var file = json.readValue(conversion, ConversionFileForm.class);
            var preview = context.getBean(BillConversionService.class).validateFile(file);
            assertThat(preview.rule()).isEqualTo(file.rule());
            assertThat(preview.source().objectKey()).isEqualTo(REQUEST);
            assertThat(preview.target().objectKey()).isEqualTo(ORDER);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_conversion WHERE number=?", Integer.class, file.number())).isZero();
            publishConversion(conversion, null);
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            var business = catalog.findForDesign(REQUEST).orElseThrow();
            var hints = business.fieldHints();
            assertThat(hints.get("priority").options()).containsExactly(new FieldOption("NORMAL", "普通", false), new FieldOption("URGENT", "紧急", false));
            assertThat(hints.get("equipment").kind()).isEqualTo(InputKind.REFERENCE);
            assertThat(hints.get("equipment").options()).isEmpty();
            assertThat(hints.get("billId").kind()).isEqualTo(InputKind.REFERENCE);
            assertThat(business.services()).singleElement().satisfies(service -> {
                assertThat(service.key(REQUEST)).isEqualTo("demo.repair.request:createRepairOrder");
                assertThat(service.privateToDocument()).isTrue();
                assertThat(service.writes()).isTrue();
                assertThat(service.inputs()).singleElement().satisfies(input -> assertThat(input.key()).isEqualTo("requestId"));
                assertThat(service.output().key()).isEqualTo("work_orderId");
                assertThat(service.revision()).isEqualTo("1");
            });
            enableMenus(APPLICATION, definitions.size());
            assertThatThrownBy(() -> context.getBean(AppDevelopmentService.class).activate(application))
                    .isInstanceOf(BizException.class).hasMessageContaining("工作流");
            assertThat(catalog.find(REQUEST)).isEmpty();
        });
    }
}
