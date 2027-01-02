package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;

@Service
@Transactional(rollbackFor = Exception.class)
@RequiredArgsConstructor
class BillExecutionTxService {
    private final BillExecutionMapper executions;
    private final JsonMapper json;

    public void recordFailures(List<BillExecution> runs, String reason) {
        runs.stream().filter(BillExecution::rolledBack).forEach(run -> executions.insertExecution(run.entry(json, reason, false)));
    }

    public BillExecutionMapper.Notice claim() {
        return executions.claim();
    }

    public void finish(BillExecutionMapper.Notice notice, String reason) {
        var state = reason == null ? "SENT" : notice.attempts() >= 5 ? "FAILED" : "PENDING";
        executions.finish(notice.executionId(), notice.attempts(), state, reason);
    }

    public void purge() {
        executions.purge();
    }
}
