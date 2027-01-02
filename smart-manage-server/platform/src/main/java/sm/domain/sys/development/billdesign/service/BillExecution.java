package sm.domain.sys.development.billdesign.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillOperationLog.Host;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;
import sm.domain.sys.development.billdesign.model.form.BillActionForm;
import sm.domain.sys.development.billdesign.model.vo.BillExecutionVO.Phase;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;

/** 每次实际执行独立跟踪。阶段只汇总调用结果，最终事务结果由最外层提交决定。 */
@Slf4j
final class BillExecution implements TransactionSynchronization {
    final String id = UUID.randomUUID().toString();
    private long start;
    private long elapsedNanos;
    private final Map<Key, Phase> phases = new LinkedHashMap<>();
    private Host host;
    private boolean active;
    private boolean rolledBack;

    private record Key(String event, String handler, String binding) {
    }

    void begin(Access owner, BillActionForm action) {
        begin(new Host(owner.model().objectKey(), owner.version(), owner.orgId(), owner.userId(), action.id(), action.handler(), Boolean.TRUE.equals(action.notifyAfterCommit())));
    }

    void begin(Host subject) {
        // 整组命令一次创建全部跟踪对象，耗时只统计本张单据的执行区间。
        start = System.nanoTime();
        host = subject;
        active = true;
        TransactionSynchronizationManager.registerSynchronization(this);
    }

    static void phase(String event, String handler, String binding, long nanos, boolean success) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        for (var callback : TransactionSynchronizationManager.getSynchronizations()) {
            if (callback instanceof BillExecution run && run.active) {
                var key = new Key(event, handler, binding);
                run.phases.compute(key, (ignored, previous) -> new Phase(event, handler, binding, previous == null ? 1 : previous.calls() + 1,
                        (previous == null ? 0 : previous.micros()) + nanos / 1000, success && (previous == null || previous.success())));
            }
        }
    }

    void end() {
        elapsedNanos = System.nanoTime() - start;
        active = false;
    }

    boolean started() {
        return host != null;
    }

    boolean rolledBack() {
        return rolledBack;
    }

    @Override
    public void afterCompletion(int status) {
        rolledBack = status == STATUS_ROLLED_BACK;
        // 外部事务的回滚不能在当前连接追加写入，用执行标识保留可检索的最终结论。
        log.info("单据操作执行标识={} 结果={}", id, switch (status) {
            case STATUS_COMMITTED -> "已提交";
            case STATUS_ROLLED_BACK -> "已回滚";
            default -> "提交结果待核对";
        });
    }

    BillExecutionMapper.Entry entry(JsonMapper json, String reason, boolean changed) {
        // 成功回执在事务内写入，失败回执在整组回滚之后另行写入。
        long elapsed = active ? System.nanoTime() - start : elapsedNanos;
        return new BillExecutionMapper.Entry(id, host.objectKey(), host.version(), host.orgId(), host.userId(), host.command(),
                host.handler(), elapsed / 1000, json.writeValueAsString(phases.values()), reason == null ? "COMMITTED" : "ROLLED_BACK",
                reason, changed && reason == null && host.notification());
    }
}
