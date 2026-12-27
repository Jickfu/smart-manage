package sm.domain.sys.message.home.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.message.home.mapper.MessageHomeMapper;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MessageHomePostgresTests {
    @Test
    void usesBeijingCalendarExcludesTargetedMessagesAndFutureBackoff() throws Exception {
        var fixture = new PostgresWriteFixture(MessageHomeMapper.class);
        var mapper = fixture.session().getMapper(MessageHomeMapper.class);
        var service = new MessageHomeService(mapper);
        var jdbc = fixture.jdbc;
        fixture.transaction.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO t_sys_email_account(id,number,name,host,port,security_mode,username,password_cipher,from_address)
                    VALUES (-92000,'home','测试','example.org',25,'NONE','test','fixture','test@example.org')
                    """);
            jdbc.update("""
                    INSERT INTO t_sys_email_task(id,scene_key,idempotency_key,account_id,account_number,from_address,
                        to_addresses,subject,html_body,status,completed_time,next_attempt_time)
                    SELECT -92100-ordinal,'test','home-'||ordinal,-92000,'test','test@example.org','[]','测试','',state,
                        CASE WHEN ordinal<=4 THEN timestamp '2027-01-01' - (ordinal-1)*interval '3 days' END,
                        CASE WHEN state='PENDING' THEN timestamp '2026-12-31 23:59' ELSE timestamp '2027-01-01 00:01' END
                    FROM unnest(ARRAY['SUCCESS','FAILED','UNKNOWN','FAILED','PENDING','RETRY_WAIT','PENDING']) WITH ORDINALITY item(state,ordinal)
                    """);
            // 待回收的失效验证码仍计入队列状态总数，但不能拉长可发送任务的等待时间。
            jdbc.update("UPDATE t_sys_email_task SET valid_until='2026-12-31 23:40', next_attempt_time='2026-12-31 23:30' WHERE id=-92107");
            var result = service.email(Clock.fixed(Instant.parse("2026-12-31T16:00:00Z"), ZoneOffset.UTC));
            assertEquals(LocalDate.of(2027, 1, 1), result.today());
            assertEquals(2, result.pending());
            assertEquals(1, result.retryWait());
            assertEquals(60, result.oldestWaitSeconds());
            assertEquals(7, result.trends().size());
            assertEquals(1, result.trends().get(6).accepted());
            assertEquals(1, result.trends().get(3).failed());
            assertEquals(1, result.trends().get(0).unknown());
            assertEquals(1, result.trends().stream().mapToLong(day -> day.failed()).sum());

            jdbc.update("""
                    INSERT INTO t_sys_inbox_message(id,scene_key,idempotency_key,title,content,status,audience_type,
                        publish_time,expire_time,create_time)
                    SELECT -92200-ordinal, CASE WHEN ordinal=3 THEN 'workflow' ELSE 'admin.broadcast' END,
                        'home-'||ordinal,'测试','测试',state,CASE WHEN ordinal=3 THEN 'USERS' ELSE 'ALL_ENABLED_USERS' END,
                        CASE WHEN state='PUBLISHED' THEN timestamp '2027-01-01' + ((ordinal-1)%2)*interval '1 day' END,
                        timestamp '2027-01-05', timestamp '2026-12-31'
                    FROM unnest(ARRAY['PUBLISHED','PUBLISHED','PUBLISHED','PENDING','PUBLISHING','FAILED']) WITH ORDINALITY item(state,ordinal)
                    """);
            var day = result.today();
            var broadcast = mapper.broadcast(day, day.atStartOfDay(), day.plusDays(1).atStartOfDay());
            assertEquals(1, broadcast.published());
            assertEquals(2, broadcast.pending());
            assertEquals(1, broadcast.failed());
        });
    }
}
