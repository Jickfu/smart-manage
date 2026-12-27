package sm.domain.sys.monitor.sql.service;

import java.time.LocalDateTime;
import java.util.UUID;

import com.alibaba.druid.pool.DruidDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.monitor.sql.converter.SqlLogConverter;
import sm.domain.sys.monitor.sql.mapper.SqlLogMapper;
import sm.domain.sys.monitor.sql.model.entity.SqlLogEntity;
import sm.domain.sys.monitor.sql.model.form.SqlLogListForm;
import sm.system.exception.BizException;
import sm.system.time.BusinessTime;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SqlConsoleTimeZonePostgresTests {
    @Test
    void returningCountsAllWritesAndAuditSearchUsesFullText() throws Exception {
        var database = new PostgresWriteFixture(SqlLogMapper.class);
        var mapper = database.session().getMapper(SqlLogMapper.class);
        var transaction = new SqlExecutionTxService(database.jdbc.getDataSource(), mapper);
        var service = new SqlService(mapper, null, transaction, Mappers.getMapper(SqlLogConverter.class), null, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.execute("CREATE TEMP TABLE console_test(id integer PRIMARY KEY) ON COMMIT DROP");
            database.jdbc.update("INSERT INTO console_test SELECT generate_series(1, 301)");
            var audit = audit("UPDATE console_test SET id = id + 500 RETURNING id /* " + "x".repeat(210) + "suffix */");
            var plan = SqlExecutionPlan.parse(audit.getSqlText());
            var result = transaction.execute(plan, 1, audit);
            assertEquals("DML", result.getType());
            assertEquals(301, result.getRowCount());
            assertEquals(1, result.getReturnedRows());
            assertTrue(result.isTruncated());
            assertTrue(result.logSuccessful());
            assertEquals(audit.getRequestId(), result.logReference());
            assertEquals(301, database.jdbc.queryForObject("SELECT count(*) FROM console_test WHERE id > 500", Integer.class));
            var query = new SqlLogListForm();
            query.setRequestId(audit.getRequestId());
            query.setKeyword("suffix");
            var preview = service.listPage(query).getRecords().getFirst();
            assertEquals(301, preview.getRowCount());
            assertEquals(1, preview.getReturnedRows());
            assertEquals(200, preview.getSqlText().length());
            assertTrue(preview.getSqlPreviewTruncated());
            assertTrue(preview.getTruncated());
            assertEquals(audit.getSqlText(), service.detail(preview.getId(), preview.getCreateTime()).getSqlText());
            assertThrows(BizException.class, () -> transaction.execute(plan, 1, audit));

            var failed = audit("INSERT INTO console_test VALUES(1); INSERT INTO console_test VALUES(1)");
            var error = transaction.execute(SqlExecutionPlan.parse(failed.getSqlText()), 1, failed);
            assertEquals("ERROR", error.getType());
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM console_test WHERE id=1", Integer.class));
            assertEquals("ERROR", failed.getResultType());
        });
    }

    private SqlLogEntity audit(String text) {
        var audit = new SqlLogEntity();
        audit.setRequestId(UUID.randomUUID().toString());
        audit.setSqlText(text);
        audit.setCreateTime(LocalDateTime.now(BusinessTime.ZONE));
        return audit;
    }

    @Test
    void restoresBeijingTimeBeforeAuditingAndReusingTheConnection() {
        try (var dataSource = new DruidDataSource()) {
            dataSource.setUrl(System.getProperty("smartManage.testDbUrl"));
            dataSource.setUsername(System.getProperty("smartManage.testDbUser"));
            dataSource.setPassword(System.getProperty("smartManage.testDbPassword"));
            dataSource.setMaxActive(1);
            var jdbc = new JdbcTemplate(dataSource);
            var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            var audit = mock(SqlLogMapper.class);
            when(audit.insert(any(SqlLogEntity.class))).thenAnswer(invocation -> {
                assertEquals("Asia/Shanghai", jdbc.queryForObject("SHOW TimeZone", String.class));
                return 1;
            });
            int backendPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
            var service = new SqlExecutionTxService(dataSource, audit);
            var plan = SqlExecutionPlan.parse("SELECT set_config('TimeZone', 'UTC', false)");
            var logEntity = new SqlLogEntity();
            logEntity.setRequestId(UUID.randomUUID().toString());

            transaction.executeWithoutResult(status -> {
                var result = service.execute(plan, 10, logEntity);
                assertEquals("QUERY", result.getType());
                assertEquals("UTC", result.getRows().getFirst().getFirst());
            });

            verify(audit).insert(logEntity);
            assertEquals(backendPid, jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            assertEquals("Asia/Shanghai", jdbc.queryForObject("SHOW TimeZone", String.class));
        }
    }
}
