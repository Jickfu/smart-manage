package sm.domain.sys.base.openapi.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.openapi.mapper.OpenApiInvocationLogMapper;
import sm.domain.sys.base.openapi.mapper.OpenApiReleaseMapper;
import sm.domain.sys.base.openapi.model.form.OpenApiListForm;
import sm.system.openapi.OpenApiOperationRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

/** 真实迁移、Mapper 和分区验证正文持久化、轻量列表、旧记录以及整月归档兼容。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiInvocationPayloadPostgresTests {
    private static final String REQUEST_ID = "verify-openapi-payload-roundtrip";
    private static final LocalDateTime REQUEST_TIME = LocalDateTime.of(2029, 1, 2, 9, 0, 1, 123_000_000);
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private OpenApiInvocationRecorder recorder;
    private OpenApiManagementService service;

    @BeforeEach
    void setUp() throws Exception {
        String url = System.getProperty("smartManage.testDbUrl");
        assertTrue(url != null && url.contains("/smart_manage_verify_"), "只能使用空库验证脚本创建的临时数据库");
        var source = new DriverManagerDataSource(url,
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(OpenApiInvocationLogMapper.class);
        configuration.addMapper(OpenApiReleaseMapper.class);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(configuration);
        factory.setPlugins(interceptor);
        var session = new SqlSessionTemplate(factory.getObject());
        var mapper = session.getMapper(OpenApiInvocationLogMapper.class);
        recorder = new OpenApiInvocationRecorder(mapper, JsonMapper.builder().build());
        service = mock(OpenApiManagementService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "invocationLogMapper", mapper);
        ReflectionTestUtils.setField(service, "releaseMapper", session.getMapper(OpenApiReleaseMapper.class));
        ReflectionTestUtils.setField(service, "operationRegistry", new OpenApiOperationRegistry(java.util.List.of()));
    }

    @AfterEach
    void cleanUp() {
        if (jdbc != null) {
            jdbc.update("DELETE FROM t_sys_openapi_invocation_log WHERE request_id = ?", REQUEST_ID);
        }
    }

    @Test
    void catalogFiltersPublishedVersionsWithinSearchScope() {
        var form = new OpenApiListForm();
        form.setKeyword("sys.basicData.items.queryByCategory");
        form.setFilters("""
                [{"field":"status","operator":"IN","values":["PUBLISHED"]},
                 {"field":"apiVersion","operator":"EQ","value":"v1"},
                 {"field":"path","operator":"CONTAINS","value":"/basic-data/"}]
                """);
        var page = service.catalogList(form);
        assertEquals(1, page.getTotal());
        var release = page.getRecords().getFirst();
        assertFalse(release.containsKey("requestSchema"));
        assertFalse(release.containsKey("responseExample"));
        assertEquals("MISSING", release.get("registrationStatus"));
        assertTrue(service.catalogDetail((Long) release.get("id")).containsKey("requestSchema"));
        form.setFilters("""
                [{"field":"status","operator":"IN","values":["DRAFT","OFFLINE"]}]
                """);
        assertEquals(0, service.catalogList(form).getTotal());
    }

    @Test
    void exactInvocationLookupHasValidPartitionedIndexesForBothIds() {
        // 小数据量下优化器可选择顺序扫描，验证可用的分区索引而不固定执行计划。
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(DISTINCT column_info.attname)
                FROM pg_index idx
                JOIN pg_attribute column_info ON column_info.attrelid = idx.indrelid AND column_info.attnum = idx.indkey[0]
                WHERE idx.indrelid = 't_sys_openapi_invocation_log'::regclass AND idx.indisvalid AND idx.indpred IS NULL
                  AND column_info.attname IN ('request_id', 'trace_id')
                """, Integer.class));
    }

    @Test
    void summaryWeightsEachCallAndCountsOnlyIdentifiedApplications() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO t_sys_openapi_invocation_log
                        (id, request_time, application_id, result_type, duration_ms, request_bytes, response_bytes)
                    VALUES (-945920201, now(), 10, 'SUCCESS', 20, 1, 1),
                           (-945920202, now(), 10, 'SUCCESS', 30, 1, 1),
                           (-945920203, now(), 11, 'SYSTEM_FAILED', 50, 1, 1),
                           (-945920204, now(), null, 'AUTHENTICATION_FAILED', 4, 1, 1),
                           (-945920205, now() - interval '25 hours', 12, 'SUCCESS', 80, 1, 1)
                    """);
            var summary = (java.util.Map<?, ?>) service.invocationStats(false).get("summary");
            var reference = jdbc.queryForMap("""
                    SELECT count(*) AS total_count, count(*) FILTER (WHERE result_type = 'SUCCESS') AS success_count,
                           round(avg(duration_ms)) AS average_duration_ms, count(DISTINCT application_id) AS application_count
                    FROM t_sys_openapi_invocation_log WHERE request_time >= now() - interval '24 hours'
                    """);
            assertEquals(reference, summary);
        });
    }

    @Test
    void invocationKeywordMatchesEitherFullIdAndRespectsColumnFilters() {
        record("{}", "{}");
        var form = new OpenApiListForm();
        form.setKeyword(REQUEST_ID);
        assertEquals(1, service.invocationList(form).getTotal());
        form.setKeyword(" trace-test ");
        assertEquals(1, service.invocationList(form).getTotal());
        form.setKeyword("verify-openapi-payload");
        assertEquals(0, service.invocationList(form).getTotal());
        form.setFilters("""
                [{"field":"resultType","operator":"IN","values":["BUSINESS_FAILED"]}]
                """);
        form.setKeyword(REQUEST_ID);
        assertEquals(0, service.invocationList(form).getTotal());
        form.setKeyword("trace-test");
        assertEquals(0, service.invocationList(form).getTotal());
    }

    @Test
    void persistedSanitizedBodiesAreReadOnlyInDetailAndKeepUtf8Limits() {
        record("{\"password\":\"never-persist\",\"description\":\"" + "中😀".repeat(5000) + "\"}",
                "{\"code\":0,\"data\":{\"requestEncryptionKey\":\"never-persist-response\",\"name\":\"业务资料\"}}");
        var row = jdbc.queryForMap("SELECT * FROM t_sys_openapi_invocation_log WHERE request_id = ?", REQUEST_ID);
        String requestBody = (String) row.get("request_body");
        assertFalse(requestBody.contains("never-persist"));
        assertFalse(((String) row.get("response_body")).contains("never-persist-response"));
        assertTrue(requestBody.getBytes(StandardCharsets.UTF_8).length <= 16384);
        assertEquals(Boolean.TRUE, row.get("request_body_truncated"));
        assertEquals(Boolean.FALSE, row.get("response_body_truncated"));

        var form = new OpenApiListForm();
        form.setFilters("[{\"field\":\"requestId\",\"operator\":\"EQ\",\"value\":\"" + REQUEST_ID + "\"}]");
        var list = service.invocationList(form);
        assertEquals(1, list.getTotal());
        assertFalse(list.getRecords().get(0).containsKey("requestBody"));
        assertFalse(list.getRecords().get(0).containsKey("responseBody"));
        var detail = service.invocationDetail(((Number) row.get("id")).longValue(), REQUEST_TIME.withNano(0));
        assertEquals(requestBody, detail.get("requestBody"));
        assertEquals(Boolean.TRUE, detail.get("requestBodyTruncated"));
        assertEquals(row.get("response_body"), detail.get("responseBody"));
    }

    @Test
    void storedDiagnosticsRemoveEncodedCredentialsAndPreserveExactNumbers() {
        var json = JsonMapper.builder().build();
        String embedded = "{\"address\":\"a@example.invalid\",\"password\":\"synthetic-contact-secret\"}";
        String encoded = json.writeValueAsString(json.writeValueAsString(Map.of("password", "synthetic-encoded-secret")));
        record(json.writeValueAsString(Map.of("email", embedded, "payload", encoded)),
                "{\"code\":0,\"data\":{\"amount\":1.2345678901234567890123456789,\"externalId\":9007199254740993}}");

        var row = jdbc.queryForMap("SELECT request_body, response_body FROM t_sys_openapi_invocation_log WHERE request_id = ?", REQUEST_ID);
        String requestBody = (String) row.get("request_body");
        assertFalse(requestBody.contains("synthetic-contact-secret"));
        assertFalse(requestBody.contains("synthetic-encoded-secret"));
        assertEquals("***", json.readTree(requestBody).get("email").asText());
        JsonNode response = json.readerFor(JsonNode.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue((String) row.get("response_body"));
        assertEquals(0, new BigDecimal("1.2345678901234567890123456789")
                .compareTo(new BigDecimal(response.get("data").get("amount").asText())));
        assertEquals("9007199254740993", response.get("data").get("externalId").asText());
    }

    @Test
    void preCaptureRowsHaveNoBodyAndFalseTruncationFlags() {
        jdbc.update("""
                INSERT INTO t_sys_openapi_invocation_log(id, request_time, request_id, result_type, duration_ms, request_bytes, response_bytes)
                VALUES (9260120401, ?, ?, 'SUCCESS', 1, 10, 10)
                """, REQUEST_TIME, REQUEST_ID);

        var detail = service.invocationDetail(9260120401L, REQUEST_TIME.withNano(0));
        assertNull(detail.get("requestBody"));
        assertNull(detail.get("responseBody"));
        assertEquals(Boolean.FALSE, detail.get("requestBodyTruncated"));
        assertEquals(Boolean.FALSE, detail.get("responseBodyTruncated"));
    }

    @Test
    void onlineAndHistoryColumnsStayIdenticalAndPayloadPartitionCanBeArchived() {
        String columnQuery = """
                SELECT column_name, data_type, is_nullable, column_default
                FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ?
                ORDER BY ordinal_position
                """;
        assertEquals(jdbc.queryForList(columnQuery, "t_sys_openapi_invocation_log"),
                jdbc.queryForList(columnQuery, "t_sys_openapi_invocation_log_history"));
        // 夹具显式创建其归档月份，避免测试依赖执行当天的滚动窗口。
        jdbc.execute("CREATE TABLE IF NOT EXISTS t_sys_openapi_invocation_log_p202901 PARTITION OF t_sys_openapi_invocation_log FOR VALUES FROM ('2029-01-01') TO ('2029-02-01')");
        record("{\"categoryNumber\":\"test\"}", "{\"code\":0,\"data\":{}}");
        transaction.executeWithoutResult(status -> {
            jdbc.execute("ALTER TABLE t_sys_openapi_invocation_log DETACH PARTITION t_sys_openapi_invocation_log_p202901");
            jdbc.execute("""
                    ALTER TABLE t_sys_openapi_invocation_log_history ATTACH PARTITION t_sys_openapi_invocation_log_p202901
                    FOR VALUES FROM ('2029-01-01') TO ('2029-02-01')
                    """);
            assertEquals("{\"categoryNumber\":\"test\"}", jdbc.queryForObject(
                    "SELECT request_body FROM t_sys_openapi_invocation_log_history WHERE request_id = ?", String.class, REQUEST_ID));
            // PostgreSQL DDL 随事务回滚，测试结束恢复在线归属，不干扰后续生命周期回归。
            status.setRollbackOnly();
        });
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_openapi_invocation_log WHERE request_id = ?", Integer.class, REQUEST_ID));
    }

    private void record(String requestBody, String responseBody) {
        recorder.record(new OpenApiInvocationRecorder.RecordCommand(REQUEST_TIME, null, "verify-payload",
                "sm_verify_payload", "test.operation", REQUEST_ID, "trace-test", "127.0.0.1", "SUCCESS", 0,
                1, requestBody.length(), responseBody.length(), null,
                requestBody.getBytes(StandardCharsets.UTF_8), responseBody.getBytes(StandardCharsets.UTF_8)));
    }
}
