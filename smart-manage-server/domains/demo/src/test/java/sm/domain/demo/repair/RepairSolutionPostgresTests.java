package sm.domain.demo.repair;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.demo.DemoSolutionFixture;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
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
    private static final String REQUEST = APPLICATION + ".request";

    /** 验证副本关闭审批以触发手工下推，原始样板的审批与投用约束另行验证。 */
    @Test
    void carriesEquipmentSiteAndPushesTheOriginalSecondAcrossMidnight() throws IOException {
        var folder = Path.of("docs", "repair");
        var equipment = withDateTimes(folder, "equipment");
        var request = withDateTimes(folder, "request");
        var target = withDateTimes(folder, "work_order");
        var conversion = json.readTree(Files.readString(folder.resolve("request-work-order.conversion.json")));
        var mappings = (ArrayNode) conversion.at("/rule/mappings");
        var mapping = mappings.addObject();
        mapping.putObject("target").put("scope", "head").put("fieldId", "reportedAt");
        mapping.putObject("value").put("kind", "FIELD").put("scope", "head").put("fieldId", "reportedAt");
        mapping.put("onNull", "ERROR");

        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long app = createApplication("repair", "设备维修");
            var designs = context.getBean(BillDesignService.class);
            for (var definition : List.of(equipment, request, target)) {
                var saved = designs.save(new BillDesignForm(null, null, definition, null, null, null, null, 9));
                designs.publish(new BillDesignForm(saved.objectKey(), saved.version(), null));
            }
            var rule = publishConversion(conversion.toString(), null);
            enableMenus(APPLICATION, 3);
            context.getBean(AppDevelopmentService.class).activate(app);
            var runtime = context.getBean(BillRuntimeService.class);
            var device = runtime.save(new BillSaveForm(equipment.objectKey(), 1, 1L, null, null, null,
                    Map.of("name", "注塑机", "site", "三号车间", "maintainedAt", "2030-04-23T16:30"), Map.of(), null, "EQ-01", null));
            var day = LocalDate.of(2030, 5, 1);
            long source = submit(REQUEST, new BillDraft(1L, day, Map.of("equipment", device, "priority", "NORMAL", "estimate", "320",
                    "issue", "异常停机", "urgencyNote", "", "reportedAt", "2030-05-01T23:59:59"), Map.of()));
            var posted = runtime.detail(new BillCommandForm(REQUEST, 1, source, null));
            assertThat(posted.values()).containsEntry("reportedAt", "2030-05-01 23:59:59")
                    .containsEntry("repairSite", "三号车间").containsEntry("maintainedAt", "2030-04-23 16:30:00");
            var receipt = context.getBean(BillPushService.class).execute(new PushExecuteForm(REQUEST, source, 1L, posted.version(), day.plusDays(1), rule.id(), 1, UUID.randomUUID().toString()));
            var order = runtime.detail(new BillCommandForm(target.objectKey(), 1, receipt.id(), null));
            assertThat(order.values()).containsEntry("reportedAt", "2030-05-01 23:59:59").containsEntry("equipment", device);
            assertThat(jdbc.queryForObject("""
                    SELECT datetime_precision FROM information_schema.columns
                    WHERE table_schema='public' AND table_name='t_demo_repair_request' AND column_name='reported_at'
                    """, Integer.class)).isZero();
        });
    }

    private BillDefinitionForm withDateTimes(Path folder, String key) throws IOException {
        var definition = (ObjectNode) json.readTree(Files.readString(folder.resolve(key + ".bill.json"))).required("definition");
        var fields = (ArrayNode) definition.at("/entities/0/fields");
        var controls = (ArrayNode) definition.at("/layout/children/0/children");
        if (!"equipment".equals(key)) {
            fields.addObject().put("id", "reportedAt").put("key", "reportedAt").put("name", "报修时间")
                    .put("type", "DATETIME").put("column", "reported_at").put("required", true);
            controls.addObject().put("id", "edit_reportedAt").put("type", "Field").put("fieldId", "reportedAt");
        }
        if (!"work_order".equals(key)) {
            var field = fields.addObject().put("id", "maintainedAt").put("key", "maintainedAt").put("name", "最近保养时间")
                    .put("type", "DATETIME").put("column", "maintained_at").put("required", true);
            controls.addObject().put("id", "edit_maintainedAt").put("type", "Field").put("fieldId", "maintainedAt");
            if ("equipment".equals(key)) {
                ((ArrayNode) definition.at("/masterData/lookupFields")).add("maintainedAt");
            } else {
                ((ArrayNode) fields.at("/0/objectRef/properties")).addObject().put("id", "field:maintainedAt").put("name", "最近保养时间").put("type", "DATETIME");
                field.putObject("rules").put("defaultSource", "REFERENCE").put("defaultFieldId", "equipment").put("referenceProperty", "field:maintainedAt");
            }
        }
        if ("request".equals(key)) {
            definition.put("workflowEnabled", false);
            fields.addObject().put("id", "repairSite").put("key", "repairSite").put("name", "报修位置")
                    .put("type", "TEXT").put("column", "repair_site").put("maxLength", 100)
                    .putObject("rules").put("defaultSource", "REFERENCE").put("defaultFieldId", "equipment").put("referenceProperty", "field:site");
            controls.addObject().put("id", "edit_repairSite").put("type", "Field").put("fieldId", "repairSite");
        }
        return json.treeToValue(definition, BillDefinitionForm.class);
    }

    @Test
    void publishesTheRepairServiceForDesignButCannotLaunchWithoutApproval() throws IOException {
        // 直接使用样板声明的审批开关，避免测试覆盖掉报修单的必审设置。
        var samples = Path.of("docs", "repair");
        var objects = List.of("equipment", "request", "work_order");
        var definitions = new ArrayList<BillDefinitionForm>();
        for (String key : objects) {
            var sample = json.readTree(Files.readString(samples.resolve(key + ".bill.json")));
            var definition = json.treeToValue(sample.required("definition"), BillDefinitionForm.class);
            assertThat(definition.objectKey()).isEqualTo(APPLICATION + "." + key);
            definitions.add(definition);
        }
        var conversion = Files.readString(samples.resolve("request-work-order.conversion.json"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long application = createApplication("repair", "设备维修");
            var designs = context.getBean(BillDesignService.class);
            for (var definition : definitions) {
                var saved = designs.save(new BillDesignForm(null, null, definition));
                var published = designs.publish(new BillDesignForm(saved.objectKey(), saved.version(), null));
                assertThat(published.publishedVersion()).isOne();
            }
            var file = json.readValue(conversion, ConversionFileForm.class);
            var preview = context.getBean(BillConversionService.class).validateFile(file);
            assertThat(preview.rule()).isEqualTo(file.rule());
            assertThat(preview.source().objectKey()).isEqualTo(REQUEST);
            assertThat(preview.target().objectKey()).isEqualTo(APPLICATION + ".work_order");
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
