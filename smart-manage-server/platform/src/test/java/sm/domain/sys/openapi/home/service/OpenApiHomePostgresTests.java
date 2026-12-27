package sm.domain.sys.openapi.home.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.openapi.home.mapper.OpenApiHomeMapper;
import sm.domain.sys.openapi.home.model.vo.OpenApiCallRankingVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiHourlyCallsVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiRecentFailureVO;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiHomePostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(OpenApiHomeMapper.class);

    @Test
    void countsVisibleResourcesSeparately() throws Exception {
        var session = database.session();
        var service = new OpenApiHomeService(session.getMapper(OpenApiHomeMapper.class));
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            long enabled = service.applications().enabled();
            database.jdbc.update("""
                    INSERT INTO t_sys_openapi_application(id,number,name,enabled,proxy_user_id,proxy_org_id,encryption_algorithm)
                    SELECT -93000-ordinal,'home-'||ordinal,'首页测试',ordinal=1,
                           (SELECT id FROM t_sys_user WHERE username='administrator'),(SELECT min(id) FROM t_sys_org),'NONE'
                    FROM generate_series(1,2) ordinal
                    """);
            // JDBC 写入不会清除同一事务内 MyBatis 的一级缓存。
            session.clearCache();
            assertThat(service.applications().enabled()).isEqualTo(enabled + 1);
            database.jdbc.update("UPDATE t_sys_openapi_release SET status='OFFLINE'");
            assertThat(service.catalog().published()).isZero();
            database.jdbc.update("UPDATE t_sys_openapi_release SET status='PUBLISHED' WHERE operation_key='sys.basicData.items.queryByCategory'");
            session.clearCache();
            assertThat(service.catalog().published()).isOne();
        });
    }

    @Test
    void usesBeijingMidnightAndRollingHoursAcrossMonthBoundary() throws Exception {
        var session = database.session();
        var service = new OpenApiHomeService(session.getMapper(OpenApiHomeMapper.class));
        var clock = Clock.fixed(Instant.parse("2027-01-31T16:15:00.123456789Z"), ZoneOffset.UTC);
        var end = LocalDateTime.parse("2027-02-01T00:15:00.123456");
        database.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            var empty = service.invocations(clock);
            assertThat(empty.hours()).hasSize(24).allMatch(hour -> hour.total() == 0 && hour.failed() == 0);
            assertThat(empty.failures()).isEmpty();
            // 两个端点、未知调用方和跨午夜的最后一小时，用于区分自然日与滚动口径。
            database.jdbc.update("""
                    INSERT INTO t_sys_openapi_invocation_log(id,request_time,application_number,operation_key,
                        result_type,duration_ms,request_bytes,response_bytes)
                    VALUES (-93101,?,'first','api.first','SUCCESS',1,0,0),
                           (-93102,?,'early','outside','SYSTEM_FAILED',1,0,0),
                           (-93103,?,'last','outside','SUCCESS',1,0,0),
                           (-93104,'2027-01-31 23:59:59','first','api.second','BUSINESS_FAILED',1,0,0),
                           (-93105,'2027-02-01 00:00:00',NULL,NULL,'AUTHENTICATION_FAILED',1,0,0),
                           (-93106,'2027-02-01 00:05:00','second','api.first','SUCCESS',1,0,0)
                    """, end.minusDays(1), end.minusDays(1).minusNanos(1000), end);
            session.clearCache();
            var overview = service.invocations(clock);
            assertThat(overview.todayTotal()).isEqualTo(2);
            assertThat(overview.todaySuccess()).isOne();
            assertThat(overview.hours().getFirst()).isEqualTo(new OpenApiHourlyCallsVO(end.minusDays(1), 1, 0));
            assertThat(overview.hours().getLast()).isEqualTo(new OpenApiHourlyCallsVO(end.minusHours(1), 3, 2));
            assertThat(overview.hours().stream().mapToLong(OpenApiHourlyCallsVO::total).sum()).isEqualTo(4);
            assertThat(overview.operations()).containsExactly(new OpenApiCallRankingVO("api.first", 2), new OpenApiCallRankingVO("api.second", 1));
            assertThat(overview.applications()).containsExactly(new OpenApiCallRankingVO("first", 2), new OpenApiCallRankingVO("second", 1));
            assertThat(overview.failures()).extracting(OpenApiRecentFailureVO::id).containsExactly(-93105L, -93104L);

            database.jdbc.update("""
                    INSERT INTO t_sys_openapi_invocation_log(id,request_time,application_number,operation_key,
                        result_type,duration_ms,request_bytes,response_bytes)
                    SELECT -93200-ordinal,'2027-02-01 00:10:00.000001','third-'||ordinal,'api.third-'||ordinal,
                           'ACCESS_DENIED',1,0,0 FROM generate_series(1,6) ordinal
                    """);
            session.clearCache();
            var ranked = service.invocations(clock);
            assertThat(ranked.failures()).extracting(OpenApiRecentFailureVO::id)
                    .containsExactly(-93201L, -93202L, -93203L, -93204L, -93205L);
            assertThat(ranked.operations()).hasSize(5);
            assertThat(ranked.applications()).hasSize(5);
        });
    }
}
