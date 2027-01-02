package sm.domain.demo.repair;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.demo.DemoSolutionFixture;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class RepairActionPostgresTests extends DemoSolutionFixture {
    private static final String REQUEST = "demo.repair.request";
    private static final String ORDER = "demo.repair.work_order";
    private static final String COMMANDS = """
            [{"id":"record","name":"整理维修结果","enabled":true,"operation":"custom","positions":["edit"],
              "handler":"normalizeText.v1","bindings":{"text":"result"},
              "steps":[{"id":"cost","entityId":"header","handler":"assignAmount.v1",
                "inputs":{"value":{"kind":"LITERAL","literal":"91.25"}},"outputs":{"value":"actualCost"}}]},
             {"id":"revise","name":"修订故障描述","enabled":true,"operation":"custom","positions":["edit"],
              "handler":"normalizeText.v1","bindings":{"text":"result"},
              "steps":[{"id":"description","entityId":"header","handler":"assignText.v1",
                "inputs":{"value":{"kind":"LITERAL","literal":"更改原报修内容"}},"outputs":{"value":"issue"}}]}]
            """;

    @Test
    void pushedOrderRequiresCommandPermissionAndRejectsServiceWritesToLockedFields() throws IOException {
        var samples = Path.of("docs", "repair");
        String equipment = Files.readString(samples.resolve("equipment.bill.json"));
        String request = Files.readString(samples.resolve("request.bill.json"));
        String conversion = Files.readString(samples.resolve("request-work-order.conversion.json"));
        var order = json.readTree(Files.readString(samples.resolve("work_order.bill.json"))).asObject();
        order.put("schemaVersion", 11).required("definition").asObject().set("commands", json.readTree(COMMANDS));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 仅在测试副本关闭审批，使用真实下推登记来源保护，再调用工单操作。
            long app = createApplication("repair", "设备维修");
            publishDesign(equipment, false);
            publishDesign(request, false);
            publishDesign(order.toString(), false);
            var rule = publishConversion(conversion, null);
            enableMenus("demo.repair", 3);
            context.getBean(AppDevelopmentService.class).activate(app);
            var runtime = context.getBean(BillRuntimeService.class);
            var device = runtime.save(new BillSaveForm("demo.repair.equipment", 1, 1L, null, null, null,
                    Map.of("name", "注塑机", "site", "三号车间", "maintainedAt", "2030-04-23T16:30"), Map.of(), null, "EQ-01", null));
            var day = LocalDate.of(2030, 5, 1);
            long source = submit(REQUEST, new BillDraft(1L, day, Map.of("equipment", device, "priority", "NORMAL", "estimate", "320",
                    "issue", "异常停机", "urgencyNote", "", "reportedAt", "2030-05-01T09:00:00"), Map.of()));
            var posted = runtime.detail(new BillCommandForm(REQUEST, 1, source, null));
            var receipt = context.getBean(BillPushService.class).execute(new PushExecuteForm(REQUEST, source, 1L, posted.version(), day, rule.id(), 1, UUID.randomUUID().toString()));
            var query = new BillCommandForm(ORDER, 1, receipt.id(), null);
            var generated = runtime.detail(query);
            var values = new HashMap<>(generated.values());
            values.put("result", "更换   电机");
            runtime.save(new BillSaveForm(ORDER, 1, 1L, receipt.id(), generated.version(), day, values, Map.of()));
            var current = runtime.detail(query);
            var record = new BillExecuteForm(ORDER, 1, 1L, receipt.id(), current.version(), "record");
            var revise = new BillExecuteForm(ORDER, 1, 1L, receipt.id(), current.version(), "revise");
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("demo:repair:work_order:listPage", "demo:repair:work_order:detail", "demo:repair:work_order:save"));
            assertThat(runtime.definition(query).definition().commands()).isEmpty();
            assertThrows(BizException.class, () -> runtime.execute(record));
            when(user.isAdministrator()).thenReturn(true);
            assertThat(assertThrows(BizException.class, () -> runtime.previewAction(revise)).getMsg()).contains("故障描述");
            assertThat(assertThrows(BizException.class, () -> runtime.execute(revise)).getMsg()).contains("故障描述");
            assertThat(runtime.detail(query).values()).isEqualTo(current.values());
            runtime.execute(record);
            var changed = runtime.detail(query);
            assertThat(changed.version()).isEqualTo(current.version() + 1);
            assertThat(changed.number()).isEqualTo(generated.number());
            assertThat(changed.values()).containsEntry("result", "更换 电机").containsEntry("actualCost", "91.25")
                    .containsEntry("issue", "异常停机").containsEntry("estimate", generated.values().get("estimate")).containsEntry("requestNo", posted.number());
        });
    }
}
