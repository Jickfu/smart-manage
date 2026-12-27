package sm.domain.sys.monitor.script.service;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.domain.sys.monitor.script.mapper.ScriptLogMapper;
import sm.domain.sys.monitor.script.mapper.ScriptMapper;
import sm.domain.sys.monitor.script.model.form.ScriptDeleteForm;
import sm.domain.sys.monitor.script.model.form.ScriptExecuteForm;
import sm.system.concurrent.DistributedMutex;
import sm.system.concurrent.DistributedMutexBusyException;
import sm.system.concurrent.PostgresDistributedMutex;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.util.TransactionUtil;
import sm.system.web.ClientIpResolver;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class ScriptExecutionPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(ScriptMapper.class, ScriptLogMapper.class);

    @ParameterizedTest
    @CsvSource({
            "ERROR, ROLLED_BACK, 脚本失败",
            "ROLLBACK_ONLY, ROLLED_BACK, 已标记回滚",
            "COMMIT_FAILURE, UNKNOWN, 结果未知",
            "AFTER_COMMIT_FAILURE, COMMITTED, 重新同步"
    })
    void atomicFailureAuditsTheActualTransactionOutcome(String scenario, String expectedResult, String message)
            throws Exception {
        var session = database.session();
        var executor = mock(ScriptExecutor.class);
        when(executor.execute(any(), any())).thenAnswer(invocation -> {
            insertScript();
            if ("ERROR".equals(scenario)) {
                return new ScriptExecutionOutcome("ERROR", "before", "脚本失败", 10, false);
            }
            if ("ROLLBACK_ONLY".equals(scenario)) {
                // 模拟脚本吃掉嵌套 REQUIRED 服务异常，外层事务已无法提交。
                database.transaction.executeWithoutResult(status -> status.setRollbackOnly());
            } else if ("AFTER_COMMIT_FAILURE".equals(scenario)) {
                TransactionUtil.afterCommit(() -> {
                    throw new BizException(ResultEnum.EXTERNAL_SERVICE_ERROR, "Quartz 任务同步失败，可执行重新同步恢复");
                });
            } else {
                // 仅在真实提交时触发约束异常，临时表随本次事务结束销毁。
                database.jdbc.execute("""
                        CREATE TEMP TABLE script_commit_check
                        (id int UNIQUE DEFERRABLE INITIALLY DEFERRED) ON COMMIT DROP
                        """);
                database.jdbc.update("INSERT INTO script_commit_check VALUES (1), (1)");
            }
            return new ScriptExecutionOutcome("SUCCESS", "before", null, 10, false);
        });
        var parameters = mock(SysParamService.class);
        when(parameters.getInt(any())).thenReturn(null);
        var service = new ScriptService(null, null, null, proxy(new ScriptExecutionTxService(executor)),
                proxy(new ScriptExecutionLogTxService(session.getMapper(ScriptLogMapper.class))),
                executor, null, null, mock(CurrentUserContext.class), parameters, mock(ClientIpResolver.class), mock(DistributedMutex.class));
        var form = new ScriptExecuteForm();
        form.setRequestId(UUID.randomUUID().toString());
        form.setContent("verify-script-" + scenario);
        try {
            var result = service.execute(form);
            assertThat(result.getStatus()).isEqualTo("ERROR");
            assertThat(result.getTransactionResult()).isEqualTo(expectedResult);
            assertThat(result.getErrorMessage()).contains(message);
            boolean committed = "COMMITTED".equals(expectedResult);
            assertThat(database.jdbc.queryForObject("SELECT count(*) FROM t_sys_script WHERE id=-4300", Integer.class))
                    .isEqualTo(committed ? 1 : 0);
            if (committed) {
                assertThat(result.getOutput()).isEqualTo("before");
            }
            assertThat(database.jdbc.queryForObject("""
                    SELECT transaction_result FROM t_sys_script_log
                    WHERE script_content=? AND execute_status='ERROR' AND error_message=?
                    """, String.class, form.getContent(), result.getErrorMessage())).isEqualTo(expectedResult);
        } finally {
            database.jdbc.update("DELETE FROM t_sys_script WHERE id=-4300");
            database.jdbc.update("DELETE FROM t_sys_script_log WHERE script_content=?", form.getContent());
        }
    }

    @Test
    void lockCoversCommitAndRegistrationPrecedesExecution() throws Exception {
        var executor = mock(ScriptExecutor.class);
        var first = new PostgresDistributedMutex(database.jdbc.getDataSource());
        var second = new PostgresDistributedMutex(database.jdbc.getDataSource());
        var logs = proxy(new ScriptExecutionLogTxService(database.session().getMapper(ScriptLogMapper.class)));
        var service = service(executor, logs, first);
        var form = request();
        when(executor.execute(any(), any())).thenAnswer(invocation -> {
            assertThat(database.jdbc.queryForObject("SELECT execute_status FROM t_sys_script_log WHERE request_id=?",
                    String.class, form.getRequestId())).isEqualTo("PENDING");
            // 使用第二条独立会话模拟另一实例，在 Spring 提交屏障处尝试取得同一把锁。
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    assertThatThrownBy(() -> second.acquire("script-console", "global"))
                            .isInstanceOf(DistributedMutexBusyException.class);
                }
            });
            return new ScriptExecutionOutcome("SUCCESS", "out\0put", null, 42, true);
        });
        try {
            var result = service.execute(form);
            assertThat(result.logSuccessful()).isTrue();
            assertThat(result.getOutput()).isEqualTo("out\0put");
            assertThat(database.jdbc.queryForObject("SELECT output FROM t_sys_script_log WHERE request_id=?", String.class,
                    form.getRequestId())).isEqualTo("out␀put");
            assertThat(result.logReference()).isEqualTo(form.getRequestId());
            assertThat(result.getTransactionResult()).isEqualTo("COMMITTED");
            assertThat(database.jdbc.queryForObject("""
                    SELECT truncated FROM t_sys_script_log WHERE request_id=? AND execute_status='SUCCESS'
                    """, Boolean.class, form.getRequestId())).isTrue();
            assertThatThrownBy(() -> service.execute(form)).isInstanceOf(BizException.class).hasMessageContaining("已受理");
        } finally {
            database.jdbc.update("DELETE FROM t_sys_script_log WHERE request_id=?", form.getRequestId());
        }
    }

    @Test
    void registeringIsRequiredAndFinalAuditFailurePreservesCommittedOutcome() {
        var executor = mock(ScriptExecutor.class);
        var logs = mock(ScriptExecutionLogTxService.class);
        var service = service(executor, logs, mock(DistributedMutex.class));
        var form = request();
        doThrow(new IllegalStateException()).doNothing().when(logs).register(any());
        assertThatThrownBy(() -> service.execute(form)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(executor);

        when(executor.execute(any(), any())).thenReturn(new ScriptExecutionOutcome("SUCCESS", "done", null, 12, false));
        doThrow(new IllegalStateException()).when(logs).complete(any(), any());
        var result = service.execute(form);
        assertThat(result.getTransactionResult()).isEqualTo("COMMITTED");
        assertThat(result.getOutput()).isEqualTo("done");
        assertThat(result.isAuditFailed()).isTrue();
        assertThat(result.logSuccessful()).isFalse();
    }

    private ScriptService service(ScriptExecutor executor, ScriptExecutionLogTxService logs, DistributedMutex mutex) {
        var parameters = mock(SysParamService.class);
        when(parameters.getInt(any())).thenReturn(null);
        return new ScriptService(null, null, null, proxy(new ScriptExecutionTxService(executor)), logs, executor, null,
                null, mock(CurrentUserContext.class), parameters, mock(ClientIpResolver.class), mutex);
    }

    private ScriptExecuteForm request() {
        var form = new ScriptExecuteForm();
        form.setRequestId(UUID.randomUUID().toString());
        form.setContent("verify-script-registration");
        return form;
    }

    @Test
    void deleteRejectsUpdateBetweenReadAndDelete() throws Exception {
        var service = new ScriptTxService(database.session().getMapper(ScriptMapper.class));
        var form = new ScriptDeleteForm();
        form.setId(-4300L);
        form.setVersion(0);
        insertScript();
        try {
            database.verifyContention(
                    () -> database.jdbc.update("UPDATE t_sys_script SET version=1 WHERE id=-4300"),
                    () -> assertThatThrownBy(() -> service.delete(form)).isInstanceOf(BizException.class));
            form.setVersion(1);
            service.delete(form);
            assertThat(database.jdbc.queryForObject("SELECT count(*) FROM t_sys_script WHERE id=-4300", Integer.class))
                    .isZero();
        } finally {
            database.jdbc.update("DELETE FROM t_sys_script WHERE id=-4300");
        }
    }

    private void insertScript() {
        database.jdbc.update("INSERT INTO t_sys_script(id,number,name,content) VALUES (-4300,'script-test','脚本','1')");
    }

    @SuppressWarnings("unchecked")
    private <Service> Service proxy(Service target) {
        var proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(database.transaction.getTransactionManager(),
                new AnnotationTransactionAttributeSource(false)));
        return (Service) proxy.getProxy();
    }
}
