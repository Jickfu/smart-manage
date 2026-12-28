package sm.domain.demo.office.travel.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cn.dev33.satoken.stp.StpUtil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.demo.common.BillSnapshotReader;
import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.travel.constant.TravelPermission;
import sm.domain.demo.office.travel.converter.TravelConverterImpl;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.mapper.TravelCostMapper;
import sm.domain.demo.office.travel.mapper.TravelMapper;
import sm.domain.demo.office.travel.model.form.ExpenseListForm;
import sm.domain.demo.office.travel.model.form.ExpenseSaveForm;
import sm.domain.demo.office.travel.model.form.TravelCostForm;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.ServiceContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelBusinessServicePostgresTests {
    private static final Long SOURCE = -944300001L;
    private static final Long INSTANCE = -944300002L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(TravelMapper.class, ExpenseMapper.class, TravelCostMapper.class);

    @BeforeAll
    static void migrate() {
        var jdbc = new PostgresWriteFixture().jdbc;
        var name = jdbc.queryForObject("SELECT current_database()", String.class);
        assertTrue(name != null && name.startsWith("smart_manage_verify_"));
        var platform = Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/platform/migration").cleanDisabled(true).validateMigrationNaming(true).load();
        try (var context = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            context.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    private TravelWorkflowParticipant participant(AtomicInteger sequence) throws Exception {
        var session = database.session();
        var resource = new TravelResource((type, action) -> {
            assertEquals(TravelResource.TYPE, type);
            assertEquals("VIEW", action);
            return new DataScope(false, false, Set.of(1L), 7L);
        });
        return new TravelWorkflowParticipant(session.getMapper(TravelMapper.class), session.getMapper(ExpenseMapper.class), new TravelConverterImpl(), (reference, input) -> "EX-TEST-" + sequence.incrementAndGet(), resource);
    }

    @Test
    void homeSummaryUsesTravelViewScopeAndReturnsZerosForEmptyScope() throws Exception {
        var mapper = database.session().getMapper(TravelMapper.class);
        var scope = new TravelResource((type, action) -> {
            assertEquals(TravelResource.TYPE, type);
            assertEquals("VIEW", action);
            return new DataScope(false, false, Set.of(1L), 7L);
        });
        var service = new TravelService(mapper, null, null, scope, null, null, null, null, null, null, null, null);
        var denied = new TravelResource((type, action) -> new DataScope(false, false, Set.of(), 7L));
        var deniedService = new TravelService(mapper, null, null, denied, null, null, null, null, null, null, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            for (int index = 0; index < 3; index++) {
                database.jdbc.update("""
                        INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,reason,estimated_amount,client_key,bill_status)
                        VALUES (?,?,?,7,current_date,'上海','广州',current_date,current_date,'出差',50,?,?)
                        """, -944307001L - index, "TR-HOME-" + index, index == 2 ? 2L : 1L, UUID.randomUUID().toString(), index == 0 ? "A" : "B");
            }
            var summary = service.homeSummary();
            assertEquals(1, summary.saved());
            assertEquals(1, summary.submitted());
            var empty = deniedService.homeSummary();
            assertEquals(0, empty.saved());
            assertEquals(0, empty.submitted());
        });
    }

    @Test
    void detailReadsHeaderAndCostsFromOneSnapshotWhileAnotherConnectionCommits() throws Exception {
        var session = database.session();
        var references = mock(OfficeReferenceReader.class);
        var resource = new TravelResource((type, action) -> new DataScope(false, false, Set.of(1L), 7L));
        var service = new TravelService(session.getMapper(TravelMapper.class), session.getMapper(ExpenseMapper.class),
                session.getMapper(TravelCostMapper.class), resource, null, new TravelConverterImpl(), null, null, null, null,
                references, new BillSnapshotReader(database.transaction.getTransactionManager()));
        long id = -944304001L;
        // 在主单已读、费用未读时，用独立连接提交表头和费用的同一笔改动。
        doAnswer(invocation -> {
            assertEquals("on", database.jdbc.queryForObject("SHOW transaction_read_only", String.class));
            CompletableFuture.runAsync(() -> database.transaction.executeWithoutResult(status -> {
                database.jdbc.update("UPDATE t_demo_travel SET estimated_amount=75,version=version+1 WHERE id=?", id);
                database.jdbc.update("UPDATE t_demo_travel_cost SET amount=75 WHERE parent_id=?", id);
            })).get(10, TimeUnit.SECONDS);
            return null;
        }).doNothing().when(references).applications(eq(TravelResource.TYPE), anyList());
        try {
            database.jdbc.update("""
                    INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,reason,estimated_amount,client_key)
                    VALUES (?,'TR-SNAPSHOT',1,7,current_date,'上海','广州',current_date,current_date,'出差',50,?)
                    """, id, UUID.randomUUID().toString());
            database.jdbc.update("""
                    INSERT INTO t_demo_travel_cost (id,parent_id,bill_kind,sort,cost_date,item,amount)
                    VALUES (?,?,'TRAVEL',1,current_date,'交通',50)
                    """, id, id);
            var before = service.detail(id);
            assertEquals("50.00", before.getEstimatedAmount());
            assertEquals(before.getEstimatedAmount(), before.getEntries().getFirst().getAmount());
            var after = service.detail(id);
            assertEquals("75.00", after.getEstimatedAmount());
            assertEquals(after.getEstimatedAmount(), after.getEntries().getFirst().getAmount());
        } finally {
            database.jdbc.update("DELETE FROM t_demo_travel_cost WHERE id=?", id);
            database.jdbc.update("DELETE FROM t_demo_travel WHERE id=?", id);
        }
    }

    @Test
    void currentNumbersRequireTravelDetailAndRemainScopedAfterRenumbering() throws Exception {
        var participant = participant(new AtomicInteger());
        var ids = List.of(-944303001L, -944303002L);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            for (int index = 0; index < ids.size(); index++) {
                database.jdbc.update("""
                INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,reason,estimated_amount,client_key)
                VALUES (?,'TR-OLD',?,7,current_date,'上海','广州',current_date,current_date,'出差',128.35,?)
                """, ids.get(index), 1L + index, UUID.randomUUID().toString());
            }
            database.jdbc.update("UPDATE t_demo_travel SET number='TR-NEW' WHERE id IN (?,?)", ids.getFirst(), ids.getLast());
            try (var login = mockStatic(StpUtil.class)) {
                assertTrue(participant.findVisibleIdsByNumber("TR-NEW", 2).isEmpty());
                assertTrue(participant.visibleNumbers(ids).isEmpty());
                login.when(() -> StpUtil.hasPermission(TravelPermission.DETAIL)).thenReturn(true);
                assertTrue(participant.findVisibleIdsByNumber("TR-OLD", 2).isEmpty());
                assertTrue(participant.findVisibleIdsByNumber("TR-", 2).isEmpty());
                assertEquals(List.of(ids.getFirst()), participant.findVisibleIdsByNumber("TR-NEW", 2));
                assertEquals(Map.of(ids.getFirst(), "TR-NEW"), participant.visibleNumbers(ids));
            }
        });
    }

    @Test
    void nodeServiceChecksRoundAndSourceAndKeepsDraftAfterRejection() throws Exception {
        var sequence = new AtomicInteger();
        var workflow = participant(sequence);
        var context = new ServiceContext(TravelResource.TYPE, SOURCE, INSTANCE, 1L, 7L);
        var inputs = Map.<String, Object>of("travelId", SOURCE.toString());
        assertThrows(IllegalStateException.class, () -> workflow.executeService(context, "createExpense", inputs));
        database.jdbc.update("""
                INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,reason,estimated_amount,bill_status,client_key,current_instance_id)
                VALUES (?,'TR-NODE',1,2,current_date,'上海','广州',current_date,current_date,'出差',128.35,'B',?,?)
                """, SOURCE, UUID.randomUUID().toString(), INSTANCE);
        try {
            database.transaction.executeWithoutResult(status -> {
                assertThrows(BizException.class, () -> workflow.executeService(context, "createExpense", Map.of("travelId", "42")));
                assertThrows(BizException.class, () -> workflow.executeService(new ServiceContext(TravelResource.TYPE, SOURCE, INSTANCE, 2L, 7L), "createExpense", inputs));
                assertThrows(BizException.class, () -> workflow.executeService(new ServiceContext(TravelResource.TYPE, SOURCE, INSTANCE - 1, 1L, 7L), "createExpense", inputs));
                assertThrows(BizException.class, () -> workflow.executeReleasedService(SOURCE, INSTANCE, "createExpense", 7L));
                assertEquals(0, sequence.get());
                workflow.executeService(context, "createExpense", inputs);
                status.setRollbackOnly();
            });
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_demo_expense WHERE source_id=?", Integer.class, SOURCE));
            Object expenseId = database.transaction.execute(status -> workflow.executeService(context, "createExpense", inputs));
            assertEquals(database.jdbc.queryForObject("SELECT id::text FROM t_demo_expense WHERE source_id=?", String.class, SOURCE), expenseId);
            assertEquals("B", database.jdbc.queryForObject("SELECT bill_status FROM t_demo_travel WHERE id=?", String.class, SOURCE));
            database.transaction.executeWithoutResult(status -> {
                var retry = new ServiceContext(TravelResource.TYPE, SOURCE, INSTANCE, 1L, 8L);
                assertEquals(expenseId, workflow.executeService(retry, "createExpense", inputs));
                workflow.completed(SOURCE, INSTANCE, WorkflowBusiness.Outcome.REJECTED);
            });
            assertEquals(2, sequence.get());
            assertEquals("A", database.jdbc.queryForObject("SELECT bill_status FROM t_demo_travel WHERE id=?", String.class, SOURCE));
            assertEquals(7L, database.jdbc.queryForObject("SELECT trigger_id FROM t_demo_expense WHERE id=? AND bill_status='A'", Long.class, Long.valueOf(expenseId.toString())));
            assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> workflow.executeService(context, "createExpense", inputs)));
        } finally {
            database.jdbc.update("DELETE FROM t_demo_expense WHERE source_id=?", SOURCE);
            database.jdbc.update("DELETE FROM t_demo_travel WHERE id=?", SOURCE);
        }
    }

    @Test
    void sourceNavigationFiltersTheRequestedRoundWithinTheExpenseViewScope() throws Exception {
        var expense = database.session().getMapper(ExpenseMapper.class);
        var resource = new ExpenseResource((type, operation) -> {
            assertEquals(ExpenseResource.TYPE, type);
            assertEquals("VIEW", operation);
            return new DataScope(false, false, Set.of(1L), 7L);
        }, expense);
        var service = new TravelService(null, expense, null, null, resource, new TravelConverterImpl(), null, null, null, null, mock(OfficeReferenceReader.class), null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            for (int index = 0; index < 3; index++) {
                database.jdbc.update("""
                        INSERT INTO t_demo_expense (id,number,org_id,applicant_id,biz_date,departure,destination,
                                start_date,end_date,reason,estimated_amount,source_id,source_number,source_instance_id)
                        VALUES (?,?,?,2,current_date,'上海','广州',current_date,current_date,'报销',128.35,?,'TR-ROUNDS',?)
                        """, SOURCE - index, "EX-ROUND-" + index, index == 2 ? 2L : 1L, SOURCE, INSTANCE - index);
            }
            var form = new ExpenseListForm();
            form.setSourceId(SOURCE);
            assertEquals(2, service.expenses(form).getRecords().size());
            form.setSourceInstanceId(INSTANCE - 1);
            assertEquals(List.of("EX-ROUND-1"), service.expenses(form).getRecords().stream().map(record -> record.getNumber()).toList());
            form.setSourceInstanceId(INSTANCE - 2);
            assertTrue(service.expenses(form).getRecords().isEmpty());
        });
    }

    @Test
    void replayPreservesSupplementedExpenseAndItsVersion() throws Exception {
        var session = database.session();
        var expense = session.getMapper(ExpenseMapper.class);
        var travel = session.getMapper(TravelMapper.class);
        var converter = new TravelConverterImpl();
        var workflow = new TravelWorkflowParticipant(travel, expense, converter, (reference, input) -> "EX-REPLAY", null);
        var resource = new ExpenseResource((type, operation) -> {
            assertEquals(ExpenseResource.TYPE, type);
            assertEquals("SAVE", operation);
            return new DataScope(false, false, Set.of(1L), 7L);
        }, expense);
        var commands = new TravelTxService(travel, expense, session.getMapper(TravelCostMapper.class), null, resource,
                null, null, converter, null, null, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("""
                    INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,
                            reason,estimated_amount,bill_status,client_key,current_instance_id,last_outcome)
                    VALUES (?,'TR-REPLAY',1,2,current_date,'上海','广州',current_date,current_date,'出差',128.35,'C',?,?,'APPROVED')
                    """, SOURCE, UUID.randomUUID().toString(), INSTANCE);
            assertEquals("EX-REPLAY", workflow.executeReleasedService(SOURCE, INSTANCE, "createExpense", 8L));
            var draftId = database.jdbc.queryForObject("SELECT id FROM t_demo_expense WHERE source_id=?", Long.class, SOURCE);
            var row = new TravelCostForm();
            row.setCostDate(LocalDate.of(2026, 1, 2));
            row.setItem("交通");
            row.setAmount("98.76");
            var form = new ExpenseSaveForm();
            form.setId(draftId);
            form.setVersion(0);
            form.setEntries(List.of(row));
            assertEquals(draftId, commands.saveExpense(form));

            // 旧版补录和工作流重放都不能抹掉已保存的实际费用。
            form.setEntries(List.of());
            var conflict = assertThrows(BizException.class, () -> commands.saveExpense(form));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), conflict.getCode());
            assertEquals("EX-REPLAY", workflow.executeReleasedService(SOURCE, INSTANCE, "createExpense", 9L));
            var saved = expense.selectById(draftId);
            assertEquals(1, saved.getVersion());
            assertEquals(8L, saved.getTriggerId());
            assertEquals(new BigDecimal("128.35"), saved.getEstimatedAmount());
            assertEquals(new BigDecimal("98.76"), saved.getActualAmount());
            assertEquals(saved.getActualAmount(), database.jdbc.queryForObject(
                    "SELECT amount FROM t_demo_travel_cost WHERE bill_kind='EXPENSE' AND parent_id=?", BigDecimal.class, draftId));
        });
    }

    @Test
    void expenseCreationRollsBackWithResultAndReplaysAfterCommit() throws Exception {
        var sequence = new AtomicInteger();
        var workflow = participant(sequence);
        database.jdbc.update("""
        INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,reason,estimated_amount,bill_status,client_key,current_instance_id)
        VALUES (?,'TR-TEST',1,2,current_date,'上海','广州',current_date,current_date,'出差',128.35,'B',?,?)
        """, SOURCE, UUID.randomUUID().toString(), INSTANCE);
        try {
            assertThrows(IllegalStateException.class, () -> workflow.executeReleasedService(SOURCE, INSTANCE, "createExpense", 7L));
            assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> workflow.completed(SOURCE, INSTANCE - 1, WorkflowBusiness.Outcome.APPROVED)));
            assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> {
                workflow.completed(SOURCE, INSTANCE, WorkflowBusiness.Outcome.APPROVED);
                workflow.executeReleasedService(SOURCE, INSTANCE, "unauthorized", 7L);
            }));
            assertEquals("B", database.jdbc.queryForObject("SELECT bill_status FROM t_demo_travel WHERE id=?", String.class, SOURCE));
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_demo_expense WHERE source_id=?", Integer.class, SOURCE));
            // 切换规则后的首号已在同一组织使用，须在同一结果交付事务中跳过，重放不再取号。
            database.jdbc.update("""
                    INSERT INTO t_demo_expense (id,number,org_id,applicant_id,biz_date,departure,destination,
                            start_date,end_date,reason,estimated_amount,source_id,source_number,source_instance_id)
                    VALUES (?,'EX-TEST-1',1,2,current_date,'上海','广州',current_date,current_date,'历史报销',128.35,?,'TR-OLD',?)
                    """, SOURCE - 1, SOURCE - 1, INSTANCE - 1);
            database.transaction.executeWithoutResult(status -> {
                workflow.completed(SOURCE, INSTANCE, WorkflowBusiness.Outcome.APPROVED);
                assertEquals("EX-TEST-2", workflow.executeReleasedService(SOURCE, INSTANCE, "createExpense", 7L));
            });
            assertEquals("EX-TEST-2", database.transaction.execute(status -> workflow.executeReleasedService(SOURCE, INSTANCE, "createExpense", 8L)));
            assertEquals(2, sequence.get());
            var result = database.jdbc.queryForMap("SELECT bill_status,estimated_amount,actual_amount,org_id,applicant_id,trigger_id FROM t_demo_expense WHERE source_id=? AND source_instance_id=?", SOURCE, INSTANCE);
            assertEquals("A", result.get("bill_status"));
            assertEquals(new BigDecimal("128.35"), result.get("estimated_amount"));
            assertEquals(new BigDecimal("0.00"), result.get("actual_amount"));
            assertEquals(1L, result.get("org_id"));
            assertEquals(2L, result.get("applicant_id"));
            assertEquals(7L, result.get("trigger_id"));
        } finally {
            database.jdbc.update("DELETE FROM t_demo_expense WHERE source_id IN (?,?)", SOURCE, SOURCE - 1);
            database.jdbc.update("DELETE FROM t_demo_travel WHERE id=?", SOURCE);
        }
    }
}
