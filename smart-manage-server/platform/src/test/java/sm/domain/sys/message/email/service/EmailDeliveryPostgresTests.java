package sm.domain.sys.message.email.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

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

import sm.domain.sys.base.user.contract.EmailCodeStateReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.message.email.contract.EmailNotificationCommand;
import sm.domain.sys.message.email.contract.SensitiveEmailNotificationCommand;
import sm.domain.sys.message.email.mapper.EmailAccountMapper;
import sm.domain.sys.message.email.mapper.EmailAttemptMapper;
import sm.domain.sys.message.email.mapper.EmailTaskMapper;
import sm.domain.sys.message.email.model.form.AccountSaveForm;
import sm.domain.sys.message.email.model.form.ComposeForm;
import sm.domain.sys.message.email.model.form.EmailRetryForm;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;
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
    private final CurrentUserContext actor = mock(CurrentUserContext.class);
    private final EmailCodeStateReader codeState = mock(EmailCodeStateReader.class);
    private final Sm4Cipher cipher = mock(Sm4Cipher.class);
    private EmailTxService target;
    private EmailTxService service;
    private EmailService emails;

    @BeforeEach
    void setUp() throws Exception {
        var session = database.session();
        target = new EmailTxService(session.getMapper(EmailAccountMapper.class),
                session.getMapper(EmailTaskMapper.class), session.getMapper(EmailAttemptMapper.class), cipher);
        var proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(transaction.getTransactionManager(), new AnnotationTransactionAttributeSource(false)));
        service = (EmailTxService) proxy.getProxy();
        emails = new EmailService(session.getMapper(EmailAccountMapper.class), users, session.getMapper(EmailTaskMapper.class),
                session.getMapper(EmailAttemptMapper.class), service, cipher, JsonMapper.builder().build(), actor, codeState);
        when(actor.getUserId()).thenReturn(100L);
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
                    List.of(" direct@example.com "), "验证", "<p>敏感内容</p>", "敏感内容", LocalDateTime.now().plusMinutes(10), "recovery:1");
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
    void manualCommandsShareOneReceiptUnderContentionAndRejectChangedParameters() throws Exception {
        seed(0);
        try {
            jdbc.update("UPDATE t_sys_email_account SET enabled=true,default_account=true WHERE id=-4200");
            when(users.requireEnabledByIds(List.of(1L))).thenReturn(Map.of(1L,
                    new UserReference(1L, "01", "测试", "tester", "user@example.com", true)));
            var form = new ComposeForm(UUID.randomUUID(), null, List.of(1L, 1L), null, null, "测试", "<p>测试</p>", null);
            assertNull(emails.composeReceipt(form.requestId()));
            AtomicReference<Long> original = new AtomicReference<>();
            database.verifyContention(() -> original.set(emails.compose(form)), () -> assertEquals(original.get(), emails.compose(form)));
            assertEquals(original.get(), emails.composeReceipt(form.requestId()));
            assertEquals(original.get(), emails.compose(new ComposeForm(form.requestId(), null, List.of(1L), List.of(), List.of(), " 测试 ", "<p>测试</p>", null)));
            assertThrows(BizException.class, () -> emails.compose(new ComposeForm(form.requestId(), null, List.of(1L), null, null, "其他", "<p>测试</p>", null)));

            Long secondId = emails.compose(new ComposeForm(UUID.randomUUID(), null, List.of(1L), null, null, "测试", "<p>测试</p>", null));
            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM t_sys_email_task WHERE account_id=-4200", Integer.class));
            jdbc.update("UPDATE t_sys_email_task SET status='UNKNOWN' WHERE account_id=-4200");
            var retry = new EmailRetryForm(original.get(), UUID.randomUUID());
            AtomicReference<Long> copy = new AtomicReference<>();
            database.verifyContention(() -> copy.set(emails.retry(retry)), () -> assertEquals(copy.get(), emails.retry(retry)));
            assertEquals(copy.get(), emails.retryReceipt(retry));
            assertThrows(BizException.class, () -> emails.retry(new EmailRetryForm(secondId, retry.requestId())));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_email_task WHERE source_task_id=?", Integer.class, original.get()));

            // 操作人隔离，已提交的命令不能因账号随后被停用而丢失原回执。
            jdbc.update("UPDATE t_sys_email_account SET enabled=false,default_account=false WHERE id=-4200");
            assertEquals(original.get(), emails.compose(form));
            assertEquals(copy.get(), emails.retry(retry));
            when(actor.getUserId()).thenReturn(101L);
            assertNull(emails.composeReceipt(form.requestId()));
            assertNull(emails.retryReceipt(retry));
        } finally {
            jdbc.update("DELETE FROM t_sys_email_task WHERE account_id=-4200");
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void normalizedRecipientsCannotAppearInMoreThanOneGroup() {
        seed(0);
        try {
            jdbc.update("UPDATE t_sys_email_account SET enabled=true,default_account=true WHERE id=-4200");
            var first = new UserReference(1L, "01", "甲", "first", "user@example.com", true);
            var second = new UserReference(2L, "02", "乙", "second", " USER@example.com ", true);
            when(users.requireEnabledByIds(List.of(1L))).thenReturn(Map.of(1L, first));
            when(users.requireEnabledByIds(List.of(2L))).thenReturn(Map.of(2L, second));
            when(users.requireEnabledByIds(List.of(1L, 2L))).thenReturn(Map.of(1L, first, 2L, second));
            assertThrows(BizException.class, () -> emails.compose(new ComposeForm(UUID.randomUUID(), null,
                    List.of(1L), List.of(2L), List.of(), "测试", "<p>测试</p>", null)));
            assertThrows(BizException.class, () -> emails.compose(new ComposeForm(UUID.randomUUID(), null,
                    List.of(1L), List.of(), List.of(1L), "测试", "<p>测试</p>", null)));
            Long id = emails.compose(new ComposeForm(UUID.randomUUID(), null, List.of(1L, 2L), null, null, "测试", "<p>测试</p>", null));
            assertEquals("[\"user@example.com\"]", service.requireTask(id).getToAddresses());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM t_sys_email_task WHERE account_id=-4200", Integer.class));
        } finally {
            jdbc.update("DELETE FROM t_sys_email_task WHERE account_id=-4200");
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void expiredOrReplacedCodesDoNotContactSmtpAndClearCiphertext() {
        seed(3);
        try (var smtp = mockStatic(Session.class)) {
            jdbc.update("UPDATE t_sys_email_account SET enabled=true WHERE id=-4200");
            jdbc.update("UPDATE t_sys_email_task SET valid_until=LOCALTIMESTAMP-interval '1 minute' WHERE id IN (-4100,-4099)");
            jdbc.update("UPDATE t_sys_email_task SET status='RETRY_WAIT',next_attempt_time=LOCALTIMESTAMP+interval '3 minutes' WHERE id=-4099");
            jdbc.update("UPDATE t_sys_email_task SET next_attempt_time=LOCALTIMESTAMP+interval '1 hour' WHERE id=-4098");
            assertNull(service.beginAttempt("worker", "expired"));
            service.cancelExpired();
            for (long taskId : List.of(-4100L, -4099L)) {
                var task = service.requireTask(taskId);
                assertEquals("CANCELLED", task.getStatus());
                assertEquals("CODE_EXPIRED", task.getErrorCategory());
                assertEquals(0, task.getAttemptCount());
                assertNull(task.getHtmlBodyCipher());
                assertNull(task.getTextBodyCipher());
                assertNull(task.getNextAttemptTime());
            }
            jdbc.update("""
                    UPDATE t_sys_email_task SET valid_until=LOCALTIMESTAMP+interval '2 minutes',issuance_scope='current:1',
                    to_addresses='["user@example.com"]',next_attempt_time=LOCALTIMESTAMP WHERE id=-4098
                    """);
            assertEquals(1, emails.dispatchPending(1));
            var obsolete = service.requireTask(-4098L);
            assertEquals("CANCELLED", obsolete.getStatus());
            assertEquals("CODE_INACTIVE", obsolete.getErrorCategory());
            assertNull(obsolete.getHtmlBodyCipher());
            assertNull(obsolete.getTextBodyCipher());
            assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM t_sys_email_attempt WHERE task_id=-4098", String.class));
            smtp.verifyNoInteractions();
        } finally {
            jdbc.update("DELETE FROM t_sys_email_attempt WHERE task_id IN (-4100,-4099,-4098)");
            jdbc.update("DELETE FROM t_sys_email_task WHERE account_id=-4200");
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    @Test
    void changedServerOrLoginRequiresAnExplicitReplacementCredential() {
        seed(0);
        try {
            assertThrows(BizException.class, () -> service.saveAccount(account("other.example.com", "example", null)));
            assertThrows(BizException.class, () -> service.saveAccount(account("example.com", "other", " ")));
            when(cipher.encrypt("replacement")).thenReturn("new-cipher");
            service.saveAccount(account("other.example.com", "other", "replacement"));
            assertEquals("new-cipher", service.requireAccount(-4200L).getPasswordCipher());
        } finally {
            jdbc.update("DELETE FROM t_sys_email_account WHERE id=-4200");
        }
    }

    private AccountSaveForm account(String host, String username, String password) {
        return new AccountSaveForm(-4200L, 0, "verify-email", "修改", host, 25, "NONE",
                username, password, "from@example.com", null, null, false, false, 1000, 1000, null);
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
            var form = new EmailRetryForm(-4100L, UUID.randomUUID());
            assertNull(emails.retryReceipt(form));
            Long copyId = emails.retry(form);
            assertEquals(copyId, emails.retry(form));
            assertEquals(copyId, emails.retryReceipt(form));
            assertNull(emails.retryReceipt(new EmailRetryForm(-4101L, form.requestId())));
            assertEquals(-4100L, service.requireTask(copyId).getSourceTaskId());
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
