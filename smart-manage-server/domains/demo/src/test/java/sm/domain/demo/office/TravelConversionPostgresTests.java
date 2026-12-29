package sm.domain.demo.office;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.Outcome;
import sm.system.workflow.WorkflowBusiness.ServiceContext;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.system.workflow.WorkflowSubmission;
import sm.test.BillConversionFixture;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 直接读办公样板的两个设计包和规则。只替换可选工作流的提交边界，后台按同一业务契约回调。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelConversionPostgresTests extends BillConversionFixture {
    private static final String SOURCE = "demo.office.travel";
    private static final String TARGET = "demo.office.expense";
    private static final long ROUND = 98001L;
    private final WorkflowSubmission workflow = mock(WorkflowSubmission.class);

    @BeforeAll
    static void migrate() {
        var database = new PostgresWriteFixture().jdbc;
        assertThat(database.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        var platform = Flyway.configure().dataSource(database.getDataSource()).locations("classpath:db/platform/migration")
                .cleanDisabled(true).validateMigrationNaming(true).load();
        try (var migration = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            migration.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    @Override
    protected void registerProviders() {
        var users = mock(UserReferenceReader.class);
        when(users.requireEnabled(1L)).thenReturn(new UserReference(1L, "TEST", "原申请人", "applicant", null, true));
        var members = mock(OrganizationMemberReader.class);
        when(members.availableOrgIds(1L)).thenReturn(List.of(1L));
        context.registerBean(WorkflowSubmission.class, () -> workflow);
        context.registerBean(UserReferenceReader.class, () -> users);
        context.registerBean(OrganizationMemberReader.class, () -> members);
    }

    @Test
    void submittedTravelCreatesOneExpenseForOriginalApplicantWithoutCopyingEstimatedRows() throws Exception {
        var examples = Path.of("docs", "office");
        String travel = Files.readString(examples.resolve("travel.bill.json"));
        String expense = Files.readString(examples.resolve("expense.bill.json"));
        String rule = Files.readString(examples.resolve("travel-expense.conversion.json"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(travel, true);
            publishDesign(expense, false);
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            assertThat(catalog.find(SOURCE).orElseThrow().services()).isEmpty();
            var original = publishConversion(rule, null);
            var participant = catalog.find(SOURCE).orElseThrow();
            var service = participant.services().getFirst();
            assertThat(service.key(SOURCE)).isEqualTo("demo.office.travel:createExpense");
            assertThat(service.privateToDocument()).isTrue();
            assertThat(service.writes()).isTrue();
            assertThat(service.inputs().getFirst().key()).isEqualTo("travelId");
            assertThat(service.output().key()).isEqualTo("expenseId");
            assertThat(service).isEqualTo(participant.releasedService("createExpense", "1"));
            when(workflow.submit(any())).thenAnswer(call -> {
                WorkflowSubmission.Command submission = call.getArgument(0);
                participant.prepareServiceSubmission(submission.businessId(), service);
                return ROUND;
            });
            var day = LocalDate.of(2030, 5, 1);
            var head = new LinkedHashMap<String, Object>(Map.of("departure", "上海", "destination", "杭州", "reason", " 客户走访 ",
                    "startDate", "2030-05-01", "endDate", "2030-05-02", "tripType", "541100000000000011", "companions", List.of()));
            head.put("department", null);
            head.put("returnDate", null);
            long id = submit(SOURCE, new BillDraft(1L, day, head, Map.of("costs", List.of(
                    Map.of("item", "车费", "costItem", "541100000000000021", "amount", "123.45", "notes", "高铁")))));
            var submitted = ArgumentCaptor.forClass(WorkflowSubmission.Command.class);
            verify(workflow).submit(submitted.capture());
            var command = submitted.getValue();
            assertThat(command.variables()).containsEntry("billId", Long.toString(id));
            assertThat(jdbc.queryForObject("SELECT target_key FROM t_sys_bill_approval_target WHERE object_key=? AND bill_id=?", String.class, SOURCE, id)).isEqualTo(TARGET);
            // 在审批途中发布新版，下一次设计发现新版，在途节点仍解析提交时绑定的旧版。
            publishConversion(rule.replace("生成差旅报销草稿", "新版报销草稿"), original);
            var updated = catalog.find(SOURCE).orElseThrow();
            assertThat(updated.services().getFirst().revision()).isEqualTo("2");
            assertThat(updated.releasedService(service.code(), service.revision())).isEqualTo(service);
            var invocation = new ServiceContext(SOURCE, id, ROUND, 1L, 950L, 1L, 1L);
            var inputs = Map.of("travelId", command.variables().get("billId"));
            // 后台任务没有登录态。缺少报销权限时不能借审批人权限；重新授权后同轮重试仍返回同一张草稿。
            doThrow(new AssertionError("后台不可读取登录人")).when(user).getUserId();
            doThrow(new AssertionError("后台不可读取当前组织")).when(user).getOrgId();
            doThrow(new AssertionError("后台不可继承会话权限")).when(user).isAdministrator();
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, Map.of("travelId", "1")));
            grant(List.of("demo:office:travel:listPage", "demo:office:travel:detail"));
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, inputs));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isZero();
            grant(List.of("demo:office:travel:listPage", "demo:office:travel:detail", "demo:office:expense:listPage", "demo:office:expense:detail", "demo:office:expense:save"));
            var result = (String) participant.executeBoundService(invocation, service, inputs);
            assertThat(participant.executeBoundService(invocation, service, inputs)).isEqualTo(result);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push WHERE workflow_instance_id=? AND published_version=1 AND create_user=1 AND request_id IS NULL", Integer.class, ROUND)).isOne();
            participant.completed(id, ROUND, Outcome.APPROVED);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_approval_target WHERE object_key=? AND bill_id=?", Integer.class, SOURCE, id)).isZero();
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, inputs));

            doReturn(1L).when(user).getUserId();
            doReturn(1L).when(user).getOrgId();
            doReturn(true).when(user).isAdministrator();
            var gateway = context.getBean(BillObjectGateway.class);
            assertThat(gateway.read(SOURCE, 1, id).header().billStatus()).isEqualTo("C");
            var draft = gateway.read(TARGET, 1, Long.parseLong(result));
            assertThat(draft.header().billStatus()).isEqualTo("A");
            assertThat(draft.header().bizDate()).isEqualTo(day);
            assertThat(draft.head().values()).containsEntry("sourceNumber", command.number()).containsEntry("estimatedAmount", "123.45")
                    .containsEntry("reason", "客户走访").containsEntry("destination", "杭州");
            assertThat(draft.entries().get("costs")).isEmpty();
        });
    }
}
