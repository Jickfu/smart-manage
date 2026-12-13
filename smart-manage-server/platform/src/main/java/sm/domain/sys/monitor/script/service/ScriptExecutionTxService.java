package sm.domain.sys.monitor.script.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/** 原子模式在执行 JavaScript 前开启事务，脚本调用的默认 REQUIRED 事务将加入此事务。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class ScriptExecutionTxService {
    private final ScriptExecutor executor;

    ScriptExecutionOutcome execute(ScriptExecutionConfig config, String content) {
        ScriptExecutionOutcome outcome = executor.execute(config, content);
        if (!"SUCCESS".equals(outcome.status())) {
            throw new ScriptExecutionFailure(outcome);
        }
        // JavaScript 即使捕获了业务异常，也无法撤销 REQUIRED 子调用标记的回滚。
        if (TransactionAspectSupport.currentTransactionStatus().isRollbackOnly()) {
            throw new ScriptExecutionFailure(new ScriptExecutionOutcome("ERROR", outcome.output(),
                    "脚本事务已标记回滚，请检查服务调用", outcome.executeDuration(), outcome.truncated()));
        }
        return outcome;
    }
}
