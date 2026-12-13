package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.time.Instant;

/** 正常值和指标不可用共用采样顺序，value 为空表示指标不可用。 */
record MonitorAlertEvaluation(long ruleId, String ruleCode, String scopeType, String scopeId,
        BigDecimal value, BigDecimal threshold, Instant sampledAt,
        int durationSeconds, BigDecimal recoveryThreshold,
        int repeatIntervalSeconds, int ruleVersion, String summary) {
    boolean violation() {
        return value != null && value.compareTo(threshold) >= 0;
    }
}
