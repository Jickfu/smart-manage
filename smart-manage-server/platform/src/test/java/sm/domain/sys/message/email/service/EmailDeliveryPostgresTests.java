package sm.domain.sys.message.email.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import jakarta.mail.Session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.message.email.contract.EmailNotificationCommand;
import sm.domain.sys.message.email.contract.SensitiveEmailNotificationCommand;
import sm.domain.sys.message.email.mapper.EmailAccountMapper;
import sm.domain.sys.message.email.mapper.EmailAttemptMapper;
import sm.domain.sys.message.email.mapper.EmailTaskMapper;
import sm.domain.sys.message.email.model.form.AccountSaveForm;
import sm.system.exception.BizException;
import sm.system.security.crypto.Sm4Cipher;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** 不连接 SMTP，使用真实领取 SQL、乐观锁和事务回读投递结果。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class EmailDeliveryPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(
            EmailAccountMapper.class, EmailTaskMapper.class, EmailAttemptMapper.class);
    private final JdbcTemplate jdbc = database.jdbc;
    private final TransactionTemplate transaction = database.transaction;
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final Sm4Cipher cipher = mock(Sm4Cipher.class);
    private EmailTxService target;
    private EmailTxService service;
    private EmailService emails;

    @BeforeEach
    void setUp() throws Exception {
        var session = database.session();
        target = new EmailTxService(session.getMapper(EmailAccountMapper.class),
                session.getMapper(EmailTaskMapper.class), session.getMapper(EmailAttemptMapper.class), null);
        var proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(transaction.getTransactionManager(), new AnnotationTransactionAttributeSource(false)));
        service = (EmailTxService) proxy.getProxy();
        emails = new EmailService(session.getMapper(EmailAccountMapper.class), users, session.getMapper(EmailTaskMapper.class),
                null, service, cipher, JsonMapper.builder().build());
    }

    @Test
    void ordinaryAndSensitiveNotificationsReuseCommittedTasksWithoutMixingBodyFormats() {
        seed(0);
        try {
            jdbc.update("UPDATE t_sys_email_account SET enabled=true,default_account=true WHERE id=-4200");
            when(users.requireEnabledByIds(List.of(1L))).thenReturn(Map.of(1L,
                    new UserReference(1L, "01", "测试", "tester", "user@example.com", true)));
            var normal = new EmailNotificationCommand("alert", " alert-1 ", List.of(1L, 1L), "通知", "<p>通知</p>", "通知");
            Long normalId = emails.enqueue(normal);
            assertEquals(normalId, emails.enqueue(normal));
            var task = service.requireTask(normalId);
            assertEquals("alert-1", task.getIdempotencyKey());
            assertEquals("[\"user@example.com\"]", task.getToAddresses());
            assertEquals("<p>通知</p>", task.getHtmlBody());
            assertEquals("通知", task.getTextBody());
            assertNull(task.getHtmlBodyCipher());

            when(cipher.encrypt("<p>敏感内容</p>")).thenReturn("cipher-html");
            when(cipher.encrypt("敏感内容")).thenReturn("cipher-text");
            var sensitive = new SensitiveEmailNotificationCommand("code", " code-1 ",
                    List.of(" direct@example.com "), "验证", "<p>敏感内容</p>", "敏感内容");
            Long sensitiveId = emails.enqueueSensitive(sensitive);
            assertEquals(sensitiveId, emails.enqueueSensitive(sensitive));
            var secret = service.requireTask(sensitiveId);
            assertEquals("[\"direct@example.com\"]", secret.getToAddresses());
            assertEquals(true, secret.getSensitiveContent());
            assertEquals("", secret.getHtmlBody());
            assertNull(secret.getTextBody());
            assertEquals("cipher-html", secret.getHtmlBodyCipher());
            assertEquals("cipher-text", secret.getTextBodyCipher());
            transaction.executeWithoutResult(status -> {
                // 原子脚本重复提交已存在的键后，同一事务仍须可写、可提交。
                assertEquals(normalId, emails.enqueue(normal));
                assertEquals(sensitiveId, emails.enqueueSensitive(sensitive));
                assertEquals(1, jdbc.update("UPDATE t_sys_email_account SET description='验证重复入队' WHERE id=-4200"));
            });
            assertEquals("验证重复入队", jdbc.queryForObject("SELECT description FROM t_sys_email_account WHERE id=-4200", String.class));
            assertEquals(2, jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_email_task WHERE account_id=-4200 AND status='PENDING'
                    AND attempt_count=0 AND max_attempts=3 AND from_address='from@example.com'
                    """, Integer.class));
        } finally {
            jdbc.update("DELETE FROM t_sys_email_task WHERE account_id=-4200");
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void outerTransactionCannotClaimOrSendMail() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed(1);
            jdbc.update("UPDATE t_sys_email_account SET enabled=true WHERE id=-4200");
            try (var smtp = mockStatic(Session.class)) {
                assertThrows(BizException.class, () -> emails.dispatchPending(1));
                smtp.verifyNoInteractions();
            }
            assertEquals("PENDING", service.requireTask(-4100L).getStatus());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_email_attempt WHERE task_id=-4100", Integer.class));
        });
    }

    @Test
    void senderTracksTheClaimedAccountForRetriesAndResends() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            seed(1);
            jdbc.update("UPDATE t_sys_email_task SET sensitive_content=false WHERE id=-4100");
            jdbc.update("""
                    UPDATE t_sys_email_account SET enabled=true,number='first',from_name='首次',
                    from_address='first@example.com' WHERE id=-4200
                    """);
            var first = service.beginAttempt("worker", "first");
            assertEquals("first@example.com", first.account().getFromAddress());
            assertEquals("首次", service.requireTask(-4100L).getFromName());
            first.task().setNextAttemptTime(first.task().getStartedTime().minusMinutes(1));
            complete(first, "RETRY_WAIT");

            jdbc.update("""
                    UPDATE t_sys_email_account SET number='second',from_name=NULL,
                    from_address='second@example.com' WHERE id=-4200
                    """);
            var second = service.beginAttempt("worker", "retry");
            assertEquals("second", second.task().getAccountNumber());
            assertEquals("second@example.com", second.task().getFromAddress());
            assertNull(service.requireTask(-4100L).getFromName());
            complete(second, "FAILED");

            jdbc.update("UPDATE t_sys_email_account SET from_address='third@example.com' WHERE id=-4200");
            Long copyId = emails.retry(-4100L);
            assertEquals("third@example.com", service.requireTask(copyId).getFromAddress());
            assertEquals("second@example.com", service.requireTask(-4100L).getFromAddress());
            jdbc.update("UPDATE t_sys_email_account SET from_address='fourth@example.com' WHERE id=-4200");
            // 测试共用一个回滚事务，LOCALTIMESTAMP 固定在建单之前；模拟下一轮派发已到期。
            jdbc.update("UPDATE t_sys_email_task SET next_attempt_time=LOCALTIMESTAMP WHERE id=?", copyId);
            var resend = service.beginAttempt("worker", "resend");
            assertEquals(copyId, resend.task().getId());
            assertEquals("fourth@example.com", resend.task().getFromAddress());
        });
    }

    @Test
    void disabledAccountFailsWithoutSmtpAndCannotBeDeletedWithHistory() {
        seed(1);
        try (var smtp = mockStatic(Session.class)) {
            assertEquals(1, emails.dispatchPending(1));
            assertEquals("ACCOUNT_DISABLED", service.requireTask(-4100L).getErrorCategory());
            assertThrows(BizException.class, () -> service.delete(-4200L, 0));
            smtp.verifyNoInteractions();
        } finally {
            jdbc.update("DELETE FROM t_sys_email_attempt WHERE task_id=-4100");
            jdbc.update("DELETE FROM t_sys_email_task WHERE account_id=-4200");
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void deleteRejectsAccountUpdateBetweenReadAndDelete() throws Exception {
        seed(0);
        try {
            database.verifyContention(
                    () -> jdbc.update("UPDATE t_sys_email_account SET version=1 WHERE id=-4200"),
                    () -> assertThrows(BizException.class, () -> target.delete(-4200L, 0)));
            service.delete(-4200L, 1);
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_email_account WHERE id=-4200", Integer.class));
        } finally {
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void retryKeepsCiphertextAndFinalOutcomesActuallyRemoveIt() {
        transaction.executeWithoutResult(transactionStatus -> {
            transactionStatus.setRollbackOnly();
            seed(4);
            var first = service.beginAttempt("worker", "retry");
            first.task().setNextAttemptTime(first.task().getStartedTime().minusHours(1));
            complete(first, "RETRY_WAIT");
            assertEquals(1, jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_email_task WHERE id=-4100 AND status='RETRY_WAIT'
                    AND html_body_cipher IS NOT NULL AND text_body_cipher IS NOT NULL AND next_attempt_time IS NOT NULL
                    """, Integer.class));
            var retry = service.beginAttempt("worker", "retry-again");
            assertEquals(2, retry.attempt().getAttemptNo());
            complete(retry, "SUCCESS");
            assertClosed(-4100, "SUCCESS");
            complete(service.beginAttempt("worker", "failed"), "FAILED");
            assertClosed(-4099, "FAILED");
            complete(service.beginAttempt("worker", "unknown"), "UNKNOWN");
            assertClosed(-4098, "UNKNOWN");
            service.cancel(-4097L, 0);
            assertClosed(-4097, "CANCELLED");
            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM t_sys_email_attempt WHERE task_id=-4100", Integer.class));
        });
    }

    @Test
    void interruptedWriteBackDoesNotReserveRestOfBatchOrAllowObsoleteResult() {
        transaction.executeWithoutResult(transactionStatus -> seed(2));
        try {
            var original = service.beginAttempt("worker", "interrupted");
            // 第二次更新未命中时，Spring 必须回滚整个写回事务，已提交的领取记录仍然存在。
            Long attemptId = original.attempt().getId();
            original.attempt().setId(-1L);
            assertThrows(IllegalStateException.class, () -> complete(original, "SUCCESS"));
            original.attempt().setId(attemptId);
            assertEquals(0, service.recoverInterrupted());
            assertEquals("SENDING", service.requireTask(-4100L).getStatus());
            assertEquals("SENDING", jdbc.queryForObject("SELECT status FROM t_sys_email_attempt WHERE task_id=-4100", String.class));
            assertEquals("PENDING", service.requireTask(-4099L).getStatus());
            var next = service.beginAttempt("other", "next");
            assertEquals(-4099L, next.task().getId());
            complete(next, "SUCCESS");
            var stale = service.requireTask(-4100L);
            jdbc.update("UPDATE t_sys_email_task SET started_time=LOCALTIMESTAMP-interval '3 hours' WHERE id=-4100");
            assertEquals(1, service.recoverInterrupted());
            assertClosed(-4100, "UNKNOWN");
            assertEquals(0, service.recoverInterrupted());
            assertEquals("UNKNOWN", jdbc.queryForObject("SELECT status FROM t_sys_email_attempt WHERE task_id=-4100", String.class));
            assertNull(service.beginAttempt("other", "none"));
            stale.setStatus("SUCCESS");
            assertThrows(IllegalStateException.class, () -> service.finishAttempt(stale, original.attempt()));
            assertClosed(-4100, "UNKNOWN");
        } finally {
            jdbc.update("DELETE FROM t_sys_email_attempt WHERE task_id IN (-4100,-4099)");
            jdbc.update("DELETE FROM t_sys_email_task WHERE account_id=-4200");
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void staleClaimWithoutAnAttemptIsNotAutomaticallyResent() {
        transaction.executeWithoutResult(transactionStatus -> {
            transactionStatus.setRollbackOnly();
            seed(1);
            jdbc.update("""
                    UPDATE t_sys_email_task SET status='SENDING',started_time=LOCALTIMESTAMP-interval '3 hours'
                    WHERE id=-4100
                    """);
            assertEquals(1, service.recoverInterrupted());
            assertClosed(-4100, "UNKNOWN");
            assertNull(service.beginAttempt("worker", "none"));
        });
    }

    @Test
    void clearsReplyToOnExistingAccount() {
        transaction.executeWithoutResult(transactionStatus -> {
            transactionStatus.setRollbackOnly();
            seed(0);
            service.saveAccount(new AccountSaveForm(-4200L, 0, "verify-email", "回读", "example.com", 25, "NONE",
                    "example", null, "from@example.com", null, "", false, false, 1000, 1000, null));
            assertNull(jdbc.queryForObject("SELECT reply_to FROM t_sys_email_account WHERE id=-4200", String.class));
        });
    }

    private void complete(EmailTxService.Delivery delivery, String status) {
        delivery.task().setStatus(status);
        delivery.attempt().setStatus("RETRY_WAIT".equals(status) ? "FAILED" : status);
        delivery.attempt().setCompletedTime(LocalDateTime.now());
        if ("SUCCESS".equals(status)) {
            delivery.task().setErrorCategory(null);
            delivery.task().setErrorMessage(null);
        }
        service.finishAttempt(delivery.task(), delivery.attempt());
    }

    private void assertClosed(long id, String status) {
        var task = service.requireTask(id);
        assertEquals(status, task.getStatus());
        assertNull(task.getNextAttemptTime());
        assertNull(task.getHtmlBodyCipher());
        assertNull(task.getTextBodyCipher());
        if ("CANCELLED".equals(status) || "SUCCESS".equals(status)) {
            assertNull(task.getErrorCategory());
            assertNull(task.getErrorMessage());
        }
    }

    private void seed(int count) {
        jdbc.update("""
                INSERT INTO t_sys_email_account(id,number,name,host,port,security_mode,username,password_cipher,from_address,reply_to)
                VALUES (-4200,'verify-email','测试','example.com',25,'NONE','example','fixture','from@example.com','reply@example.com')
                """);
        for (int index = 0; index < count; index++) {
            jdbc.update("""
                    INSERT INTO t_sys_email_task(id,scene_key,idempotency_key,account_id,account_number,from_address,
                        to_addresses,subject,html_body,status,sensitive_content,html_body_cipher,text_body_cipher,
                        next_attempt_time,create_time,error_category,error_message)
                    VALUES (?,'test',?,-4200,'verify-email','from@example.com','[]','测试','','PENDING',true,
                        'fixture-html','fixture-text',LOCALTIMESTAMP,LOCALTIMESTAMP,'previous','previous')
                    """, -4100 + index, "test-delivery-" + index);
        }
    }
}
