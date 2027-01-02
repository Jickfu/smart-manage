package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.function.Function;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillOperationLog;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 来源规则、目标组和目标保存插件共享一次执行标识。仅在原业务事务中登记结果。 */
@Component
@RequiredArgsConstructor
class BillOperationLogWriter implements BillOperationLog {
    private final BillExecutionMapper executions;
    private final JsonMapper json;

    @Override
    public <T> T capture(Host host, List<Sample> prepared, Function<Recorder, T> operation) {
        check(TransactionSynchronizationManager.isActualTransactionActive(), "执行记录须参与业务事务");
        var run = new BillExecution();
        run.begin(host);
        try {
            Recorder recorder = sample -> BillExecution.phase(sample.event(), sample.handler(), sample.binding(), sample.nanos(), sample.success());
            prepared.forEach(recorder::phase);
            var result = operation.apply(recorder);
            check(executions.insertExecution(run.entry(json, null, false)) == 1, "登记执行记录失败");
            return result;
        } finally {
            run.end();
        }
    }
}
