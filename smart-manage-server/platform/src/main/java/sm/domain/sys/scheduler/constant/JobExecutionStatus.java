package sm.domain.sys.scheduler.constant;

import java.util.Arrays;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 定时任务执行实例状态。 */
public enum JobExecutionStatus {
    RUNNING, SUCCESS, FAILED, SKIPPED, UNKNOWN;

    public static JobExecutionStatus require(String value) {
        return Arrays.stream(values())
                .filter(status -> status.name().equals(value))
                .findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "执行状态不合法"));
    }
}
