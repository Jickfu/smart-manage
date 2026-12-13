package sm.domain.sys.monitor.script.service;

import java.util.function.Consumer;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 原子模式在执行 JavaScript 前开启事务，脚本调用的默认 REQUIRED 事务将加入此事务。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class ScriptExecutionTxService {
    private final ScriptExecutor executor;

    ScriptExecutionOutcome execute(ScriptExecutionConfig config, String content, Consumer<ScriptExecutionOutcome> onCommitted) {
        ScriptExecutionOutcome outcome = executor.execute(config, content);
        if (!"SUCCESS".equals(outcome.status())) {
            throw new ScriptExecutionFailure(outcome);
        }
        // JavaScript 即使捕获了业务异常，也无法撤销 REQUIRED 子调用标记的回滚。
        if (TransactionAspectSupport.currentTransactionStatus().isRollbackOnly()) {
            throw new ScriptExecutionFailure(new ScriptExecutionOutcome("ERROR", outcome.output(),
                    "脚本事务已标记回滚，请检查服务调用", outcome.executeDuration(), outcome.truncated()));
        }
        // 其他 afterCommit 回调抛错时，事务代理不会返回方法结果，但仍会通知实际完成状态。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    onCommitted.accept(outcome);
                }
            }
        });
        return outcome;
    }
}
