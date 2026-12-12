package sm.domain.sys.message.email.service;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.message.email.mapper.EmailAccountMapper;
import sm.domain.sys.message.email.mapper.EmailAttemptMapper;
import sm.domain.sys.message.email.mapper.EmailTaskMapper;
import sm.domain.sys.message.email.model.form.AccountSaveForm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 不连接 SMTP，使用真实领取 SQL、乐观锁和事务回读投递结果。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class EmailDeliveryPostgresTests {
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private EmailTxService service;

    @BeforeEach
    void setUp() throws Exception {
        var source = new DriverManagerDataSource(System.getProperty("smartManage.testDbUrl"),
                System.getProperty("smartManage.testDbUser"), System.getProperty("smartManage.testDbPassword"));
        jdbc = new JdbcTemplate(source);
        var manager = new DataSourceTransactionManager(source);
        transaction = new TransactionTemplate(manager);
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setLocalCacheScope(org.apache.ibatis.session.LocalCacheScope.STATEMENT);
        configuration.addMapper(EmailAccountMapper.class);
        configuration.addMapper(EmailTaskMapper.class);
        configuration.addMapper(EmailAttemptMapper.class);
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(configuration);
        factory.setDataSource(source);
        factory.setPlugins(plugins);
        var session = new SqlSessionTemplate(factory.getObject());
        var proxy = new ProxyFactory(new EmailTxService(session.getMapper(EmailAccountMapper.class),
                session.getMapper(EmailTaskMapper.class), session.getMapper(EmailAttemptMapper.class), null));
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource(false)));
        service = (EmailTxService) proxy.getProxy();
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
