package sm.domain.sys.monitor.sql.service;

import java.sql.SQLTimeoutException;

import org.junit.jupiter.api.Test;

import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SqlExecutionPlanTests {

    @Test
    void acceptsSingleQuery() {
        SqlExecutionPlan plan = SqlExecutionPlan.parse("select 1 as value");
        assertEquals("QUERY", plan.type());
        assertEquals(1, plan.statements().size());
    }

    @Test
    void acceptsMultipleInsertsAsAtomicBatch() {
        SqlExecutionPlan plan = SqlExecutionPlan.parse("insert into a(id) values (1); insert into a(id) values (2)");
        assertEquals("DML", plan.type());
        assertEquals(2, plan.statements().size());
    }

    @Test
    void rejectsMixedMultipleStatements() {
        assertThrows(BizException.class,
                () -> SqlExecutionPlan.parse("insert into a(id) values (1); update a set id = 2"));
    }

    @Test
    void distinguishesMainWriteAndReadOnlyCte() {
        assertEquals("DML", SqlExecutionPlan.parse("with source as (select 1) update example set value = 1").type());
        assertEquals("QUERY", SqlExecutionPlan.parse("with source as (select 1) select * from source").type());
        assertEquals("DDL", SqlExecutionPlan.parse("select 1 as id into example").type());
        assertThrows(BizException.class, () -> SqlExecutionPlan.parse(
                "with removed as (delete from example returning id) select id from removed"));
    }

    @Test
    void exhaustedBatchDeadlineDoesNotGrantAnotherStatementWindow() {
        assertThrows(SQLTimeoutException.class, () -> SqlExecutionTxService.remainingSeconds(System.nanoTime() - 1));
    }

    @Test
    void rejectsTransactionControlStatements() {
        assertThrows(BizException.class, () -> SqlExecutionPlan.parse("commit"));
    }
}
