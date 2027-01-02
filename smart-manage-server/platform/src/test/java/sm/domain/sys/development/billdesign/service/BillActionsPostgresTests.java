package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.billdesign.model.form.BillActionBatchForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillActionsPostgresTests extends BillConversionFixture {
    private static final String KEY = "sys.base.travel_commands";
    private static final String PREFIX = "sys:base:travel_commands:";

    @Override
    protected void registerProviders() {
        // 仅使用平台内置处理器，验证不安装业务领域的情况。
    }

    @Test
    void commandUpgradeChecksTheEntireBatchIncludingRetiredNumbers() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign("{\"definition\":" + BillActionsTests.MODEL + "}", false);
            var designs = context.getBean(BillDesignService.class);
            var installed = designs.detail(new BillDesignForm(KEY, null, null));
            var next = json.readTree(BillActionsTests.MODEL).asObject();
            var original = next.required("commands").get(0);
            var commands = next.putArray("commands");
            for (String key : List.of("clean", "normalize")) {
                commands.add(original.deepCopy().asObject().put("id", key));
            }
            var saved = designs.save(new BillDesignForm(KEY, installed.version(), json.treeToValue(next, BillDefinitionForm.class)));
            var published = designs.publish(new BillDesignForm(KEY, saved.version(), null));
            assertThat(jdbc.queryForList("SELECT number FROM t_sys_permission WHERE starts_with(number, ?)", String.class, PREFIX + "command_"))
                    .containsExactlyInAnyOrder(PREFIX + "command_trim", PREFIX + "command_clean", PREFIX + "command_normalize");
            // 保留现有两条，追加一个新编码和一个已移除的编码，后者即使停用也不能复用。
            commands.add(original.deepCopy().asObject().put("id", "another"));
            commands.add(original.deepCopy().asObject().put("enabled", false));
            var draft = designs.save(new BillDesignForm(KEY, published.version(), json.treeToValue(next, BillDefinitionForm.class)));
            var conflict = assertThrows(BizException.class, () -> designs.plan(new BillDesignForm(KEY, draft.version(), null)));
            assertThat(conflict.getMsg()).contains("已退役", "trim");
        });
    }

    @Test
    void groupExecutionRecordsOnlyCommittedNotificationsAndRedactsParameters() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String model = BillActionsTests.MODEL.replace("\"handler\":", "\"batchMode\":\"GROUP\",\"notifyAfterCommit\":true,\"handler\":");
            publishDesign("{\"schemaVersion\":11,\"definition\":" + model + "}", false);
            var service = context.getBean(BillRuntimeService.class);
            long id = Long.parseLong(service.save(new BillSaveForm(KEY, 1, 1L, null, null, LocalDate.of(2030, 1, 1),
                    Map.of("reason", "出差    私有参数"), Map.of(), UUID.randomUUID())));
            var query = new BillCommandForm(KEY, 1, id, null);
            var before = service.detail(query);
            var preview = service.previewAction(new BillExecuteForm(KEY, 1, 1L, id, before.version(), "trim"));
            assertThat(preview.changes()).hasSize(1);
            assertThat(service.detail(query).version()).isEqualTo(before.version());
            assertThat(context.getBean(BillDesignService.class).recentExecutions(Map.of(KEY, 1))).isEmpty();
            long other = Long.parseLong(service.save(new BillSaveForm(KEY, 1, 1L, null, null, LocalDate.of(2030, 1, 2),
                    Map.of("reason", "出差   另一张 私有参数"), Map.of(), UUID.randomUUID())));
            var otherQuery = new BillCommandForm(KEY, 1, other, null);
            var batch = new BillActionBatchForm(KEY, 1, 1L, "trim", "GROUP", List.of(
                    new BillActionBatchForm.Item(other, service.detail(otherQuery).version()), new BillActionBatchForm.Item(id, before.version())));
            var result = service.executeBatch(batch);
            assertThat(result.records()).extracting(row -> row.id()).containsExactly(other, id);
            assertThat(service.detail(otherQuery).values()).containsEntry("reason", "出差 另一张 私有参数");
            assertThat(service.detail(query).values()).containsEntry("reason", "出差 私有参数");
            var designs = context.getBean(BillDesignService.class);
            var executions = designs.recentExecutions(Map.of(KEY, 1));
            assertThat(executions).hasSize(2).allSatisfy(execution -> {
                assertThat(execution.delivery()).isEqualTo("PENDING");
                assertThat(execution.phases()).hasSize(1);
                assertThat(json.writeValueAsString(execution)).doesNotContain("私有参数");
            });
            assertThat(executions).extracting(item -> item.executionId()).containsExactlyInAnyOrder(
                    result.records().getFirst().executionId(), result.records().getLast().executionId());
            // 同连接内只验证领取 SQL 和超时回执，不触发投递。整个外层事务回滚后没有可领取的通知。
            var tasks = context.getBean(BillExecutionTxService.class);
            var first = tasks.claim();
            var second = tasks.claim();
            assertThat(first.executionId()).isNotEqualTo(second.executionId());
            assertThat(tasks.claim()).isNull();
            jdbc.update("UPDATE t_sys_bill_operation_execution SET next_attempt=localtimestamp WHERE execution_id=?", first.executionId());
            var retry = tasks.claim();
            assertThat(retry.executionId()).isEqualTo(first.executionId());
            assertThat(retry.attempts()).isEqualTo(2);
            tasks.finish(first, null);
            tasks.finish(retry, "投递失败");
            tasks.finish(second, null);
            assertThat(designs.recentExecutions(Map.of(KEY, 1))).extracting(item -> item.delivery()).containsExactlyInAnyOrder("PENDING", "SENT");
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_operation_execution WHERE object_key=?", Integer.class, KEY)).isZero();
    }

    @Test
    void customCommandRequiresItsOwnGrantAndAnEditableVersion() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign("{\"definition\":" + BillActionsTests.MODEL + "}", false);
            var service = context.getBean(BillRuntimeService.class);
            long id = Long.parseLong(service.save(new BillSaveForm(KEY, 1, 1L, null, null, LocalDate.of(2030, 1, 1),
                    Map.of("reason", "出差    申请"), Map.of(), UUID.randomUUID())));
            var query = new BillCommandForm(KEY, 1, id, null);
            var before = service.detail(query);
            var command = new BillExecuteForm(KEY, 1, 1L, id, before.version(), "trim");
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of(PREFIX + "listPage", PREFIX + "detail", PREFIX + "save"));
            assertThat(service.definition(query).permissions()).doesNotContain("command_trim");
            assertThat(service.definition(query).definition().commands()).isEmpty();
            assertThatThrownBy(() -> service.execute(command)).isInstanceOf(BizException.class);
            grant(List.of(PREFIX + "listPage", PREFIX + "detail", PREFIX + "command_trim"));
            assertThatThrownBy(() -> service.execute(command)).isInstanceOf(BizException.class);
            grant(List.of(PREFIX + "listPage", PREFIX + "detail", PREFIX + "save", PREFIX + "command_trim"));
            assertThat(service.definition(query).permissions()).contains("command_trim");
            assertThat(service.definition(query).definition().commands()).hasSize(1);
            assertThatThrownBy(() -> service.execute(new BillExecuteForm(KEY, 1, 2L, id, before.version(), "trim"))).isInstanceOf(BizException.class);
            assertThat(service.execute(command)).isEqualTo(Long.toString(id));
            assertThatThrownBy(() -> service.execute(command)).isInstanceOf(BizException.class);
            var changed = service.detail(query);
            assertThat(changed.values()).containsEntry("reason", "出差 申请");
            assertThat(changed.version()).isEqualTo(before.version() + 1);
            // 升到当前版本后仍要由服务端重新判断条件，不能只依靠页面禁用。
            assertThatThrownBy(() -> service.execute(new BillExecuteForm(KEY, 1, 1L, id, changed.version(), "trim"))).isInstanceOf(BizException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_permission WHERE number=?", Integer.class, PREFIX + "command_trim")).isOne();
        });
    }
}
