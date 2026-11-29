package sm.domain.sys.scheduler.constant;

import java.util.Arrays;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 定时任务定义状态。 */
public enum JobStatus {
    ENABLED, PAUSED;

    public static JobStatus require(String value) {
        return Arrays.stream(values())
                .filter(status -> status.name().equals(value))
                .findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "任务状态不合法"));
    }
}
