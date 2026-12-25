package sm.domain.demo.office.travel.service;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.demo.office.travel.converter.TravelConverterImpl;
import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.domain.demo.office.travel.mapper.TravelMapper;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelActionPostgresTests {
    private static final Long SOURCE = -944300001L;
    private static final Long INSTANCE = -944300002L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(TravelMapper.class, ExpenseMapper.class);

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

    @Test
    void expenseCreationRollsBackWithResultAndReplaysAfterCommit() throws Exception {
        var session = database.session();
        var sequence = new AtomicInteger();
        var action = new TravelWorkflowParticipant(session.getMapper(TravelMapper.class), session.getMapper(ExpenseMapper.class), new TravelConverterImpl(), (reference, input) -> "EX-TEST-" + sequence.incrementAndGet());
        database.jdbc.update("""
        INSERT INTO t_demo_travel (id,number,org_id,applicant_id,biz_date,departure,destination,start_date,end_date,reason,estimated_amount,bill_status,client_key,current_instance_id)
        VALUES (?,'TR-TEST',1,2,current_date,'上海','广州',current_date,current_date,'出差',128.35,'B',?,?)
        """, SOURCE, UUID.randomUUID().toString(), INSTANCE);
        try {
            assertThrows(IllegalStateException.class, () -> action.executeAction(SOURCE, INSTANCE, "createExpense", 7L));
            assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> action.completed(SOURCE, INSTANCE - 1, WorkflowBusiness.Outcome.APPROVED)));
            assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> {
                action.completed(SOURCE, INSTANCE, WorkflowBusiness.Outcome.APPROVED);
                action.executeAction(SOURCE, INSTANCE, "unauthorized", 7L);
            }));
            assertEquals("B", database.jdbc.queryForObject("SELECT bill_status FROM t_demo_travel WHERE id=?", String.class, SOURCE));
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_demo_expense WHERE source_id=?", Integer.class, SOURCE));
            database.transaction.executeWithoutResult(status -> {
                action.completed(SOURCE, INSTANCE, WorkflowBusiness.Outcome.APPROVED);
                assertEquals("EX-TEST-1", action.executeAction(SOURCE, INSTANCE, "createExpense", 7L));
            });
            assertEquals("EX-TEST-1", database.transaction.execute(status -> action.executeAction(SOURCE, INSTANCE, "createExpense", 8L)));
            assertEquals(1, sequence.get());
            var result = database.jdbc.queryForMap("SELECT bill_status,estimated_amount,actual_amount,org_id,applicant_id,trigger_id FROM t_demo_expense WHERE source_id=? AND source_instance_id=?", SOURCE, INSTANCE);
            assertEquals("A", result.get("bill_status"));
            assertEquals(new BigDecimal("128.35"), result.get("estimated_amount"));
            assertEquals(new BigDecimal("0.00"), result.get("actual_amount"));
            assertEquals(1L, result.get("org_id"));
            assertEquals(2L, result.get("applicant_id"));
            assertEquals(7L, result.get("trigger_id"));
        } finally {
            database.jdbc.update("DELETE FROM t_demo_expense WHERE source_id=?", SOURCE);
            database.jdbc.update("DELETE FROM t_demo_travel WHERE id=?", SOURCE);
        }
    }
}
