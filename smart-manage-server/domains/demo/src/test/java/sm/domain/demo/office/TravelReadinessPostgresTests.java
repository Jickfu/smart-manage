package sm.domain.demo.office;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.appworkspace.service.WorkspaceReadinessService;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

/** 从办公差旅方案检查正式菜单、真实任职及下推字段冻结，均在验证库回滚。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelReadinessPostgresTests extends TravelSolutionFixture {
    private static final LocalDate DAY = LocalDate.of(2030, 5, 1);

    private void publish() {
        publishDesign(sample("travel.bill.json"), false);
        publishDesign(sample("expense.bill.json"), false);
        publishConversion(sample("travel-expense.conversion.json"), null);
    }

    private String sample(String name) {
        try {
            return Files.readString(Path.of("docs", "office", name));
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    @Test
    void permissionsExplainTheSelectedTaskWithoutCreatingBills() {
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publish();
                var service = context.getBean(WorkspaceReadinessService.class);
                var config = service.inspect(new WorkspaceReadinessForm("demo.office", null, Scenario.CONFIG, null, null));
                assertThat(config.objects()).extracting(item -> item.key()).contains(SOURCE, TARGET);
                assertThat(config.items()).noneMatch(item -> "BLOCK".equals(item.status()));
                jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (99513,'travel_verify','财务复核','travel_verify','')");
                jdbc.update("INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary) VALUES (99514,99513,1,'财务',true)");
                jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (99515,'差旅复核','travel_audit')");
                jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (99516,99513,1,99515)");
                jdbc.update("""
                        INSERT INTO t_sys_role_perms(id,role_id,permission_id)
                        SELECT 99520+row_number() OVER(ORDER BY id),99515,id FROM t_sys_permission
                        WHERE number IN ('demo:office:expense:listPage','demo:office:expense:detail')
                        """);
                var read = new WorkspaceReadinessForm("demo.office", TARGET, Scenario.READ, 99513L, 1L);
                var result = service.inspect(read);
                assertThat(result.items()).noneMatch(item -> "BLOCK".equals(item.status()));
                assertThat(result.items()).extracting(Item::reason).anyMatch(text -> text.contains("差旅复核"));
                var save = service.inspect(new WorkspaceReadinessForm("demo.office", TARGET, Scenario.EDIT, 99513L, 1L));
                assertThat(save.items()).anyMatch(item -> item.status().equals("BLOCK") && item.reason().contains("save"));
                jdbc.update("UPDATE t_sys_menu SET enabled=false WHERE component='demo/office/expense'");
                assertThat(service.inspect(read).items()).anyMatch(item -> item.status().equals("BLOCK") && item.check().equals("菜单入口"));
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isZero();
                assertThat(user.getUserId()).isEqualTo(1L);
            });
        }
    }

    @Test
    void aStoredRequestCannotBeReusedForAnotherCommand() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publish();
            var runtime = context.getBean(BillRuntimeService.class);
            var draft = travelDraft(DAY, Map.of());
            var rows = draft.entries().get("costs").stream().map(values -> new BillSaveForm.Row(null, values)).toList();
            var request = new BillSaveForm(SOURCE, 1, 1L, null, null, DAY, draft.values(), Map.of("costs", rows), UUID.randomUUID());
            var id = Long.valueOf(runtime.save(request));
            assertThat(runtime.save(request)).isEqualTo(id.toString());
            assertThat(runtime.detail(new BillCommandForm(SOURCE, 1, id, null)).number()).isEqualTo("CCSQ203005000001");
            assertThatThrownBy(() -> runtime.submit(request)).isInstanceOf(BizException.class).hasMessageContaining("同一新增请求");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_travel", Integer.class)).isOne();
        });
    }

    private PushReceiptVO push(BillRuntimeService runtime) {
        long source = submitTravel(DAY);
        int version = runtime.detail(new BillCommandForm(SOURCE, 1, source, null)).version();
        long rule = jdbc.queryForObject("SELECT id FROM t_sys_bill_conversion WHERE number='createExpense'", Long.class);
        return context.getBean(BillPushService.class).execute(new PushExecuteForm(SOURCE, source, 1L, version, DAY, rule, 1, UUID.randomUUID().toString()));
    }

    private ObjectNode revisedExpense(String rule, String value) {
        var model = (ObjectNode) json.readTree(sample("expense.bill.json")).path("definition");
        model.remove("sourceLockedFields");
        for (var field : model.at("/entities/0/fields")) {
            if ("estimatedAmount".equals(field.path("key").asString())) {
                ((ObjectNode) field).putObject("rules").put(rule, value);
                return model;
            }
        }
        throw new AssertionError("样板缺少预计金额");
    }

    @Test
    void publicationAndDeliveryUseEachDraftsOriginalProtectionAcrossReleases() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publish();
            var runtime = context.getBean(BillRuntimeService.class);
            var delivery = context.getBean(BillDelivery.class);
            var higher = revisedExpense("min", "200");
            var preview = delivery.plan(TARGET, higher.toString(), Map.of());
            var receipt = push(runtime);
            // 预检后新增下推草稿，正式安装必须重新查到刚冻结的金额。
            assertThatThrownBy(() -> delivery.install(preview)).isInstanceOf(BizException.class).hasMessageContaining("预计金额");

            var copy = new LinkedHashMap<>(runtime.detail(new BillCommandForm(TARGET, 1, receipt.id(), null)).values());
            copy.put("estimatedAmount", "50");
            var manual = Long.valueOf(runtime.save(new BillSaveForm(TARGET, 1, 1L, null, null, DAY, copy, Map.of("costs", List.of()), UUID.randomUUID())));
            // 只有手工草稿低于 100，能补录，不应妨碍安装。新版移除保护设置，也不能改变旧单的冻结项。
            delivery.install(delivery.plan(TARGET, revisedExpense("min", "100").toString(), Map.of()));
            assertThat(runtime.detail(new BillCommandForm(TARGET, 2, manual, null)).lockedFields()).isEmpty();
            assertThatThrownBy(() -> delivery.plan(TARGET, higher.toString(), Map.of())).isInstanceOf(BizException.class).hasMessageContaining("预计金额");
            var calculated = revisedExpense("sumFieldId", "expenseCosts_amount");
            assertThatThrownBy(() -> delivery.plan(TARGET, calculated.toString(), Map.of())).isInstanceOf(BizException.class).hasMessageContaining("已由下推保护");
            var designs = context.getBean(BillDesignService.class);
            var current = designs.detail(new BillDesignForm(TARGET, null, null));
            var draft = designs.save(new BillDesignForm(TARGET, current.version(), json.treeToValue(higher, BillDefinitionForm.class)));
            var request = new BillDesignForm(TARGET, draft.version(), null);
            try (var permissions = mockStatic(StpUtil.class)) {
                permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
                assertThatThrownBy(() -> designs.plan(request)).isInstanceOf(BizException.class).hasMessageContaining("预计金额");
                assertThatThrownBy(() -> designs.publish(request)).isInstanceOf(BizException.class).hasMessageContaining("预计金额");
            }
            assertThat(designs.detail(request).publishedVersion()).isEqualTo(2);
        });
    }

    @Test
    void sourceFieldsRemainProtectedAfterTheTargetIsRepublished() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publish();
            var runtime = context.getBean(BillRuntimeService.class);
            var receipt = push(runtime);
            var designs = context.getBean(BillDesignService.class);
            var current = designs.detail(new BillDesignForm(TARGET, null, null));
            var model = (ObjectNode) json.readTree(sample("expense.bill.json")).path("definition");
            model.remove("sourceLockedFields");
            publishTravelBatch(new BillDesignForm(TARGET, current.version(), json.treeToValue(model, BillDefinitionForm.class)));
            var command = new BillCommandForm(TARGET, 2, receipt.id(), null);
            var original = runtime.detail(command);
            assertThat(original.number()).isEqualTo("CLBX203005000001");
            assertThat(original.lockedFields()).contains("expenseHead_estimatedAmount", "expenseHead_sourceNumber");
            var line = new BillSaveForm.Row(null, Map.of("costDate", "2030-05-01", "item", "车费", "costItem", "541100000000000021", "amount", "98.00", "notes", "高铁"));
            var values = new LinkedHashMap<>(original.values());
            var correction = new BillSaveForm(TARGET, 2, 1L, receipt.id(), original.version(), DAY, values, Map.of("costs", List.of(line)));
            runtime.save(correction);
            var stored = runtime.detail(command);
            assertThat(new java.math.BigDecimal(stored.values().get("actualAmount").toString())).isEqualByComparingTo("98.00");
            values.put("estimatedAmount", "10000");
            var forged = new BillSaveForm(TARGET, 2, 1L, receipt.id(), stored.version(), DAY, values, Map.of("costs", List.of(line)));
            assertThatThrownBy(() -> runtime.save(forged)).isInstanceOf(BizException.class).hasMessageContaining("下推生成的字段不能修改");
            assertThat(runtime.detail(command).values()).containsEntry("estimatedAmount", "123.45");
        });
    }
}
