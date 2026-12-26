package sm.domain.sys.monitor.common.util;

import java.time.LocalDateTime;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 日志查询公共参数校验。 */
public final class LogQueryValidator {
    private LogQueryValidator() {
    }

    public static void validateTimeRange(LocalDateTime beginTime, LocalDateTime endTime) {
        if (beginTime != null && endTime != null && beginTime.isAfter(endTime)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "开始时间不能晚于结束时间");
        }
    }

    /** 详情按 ID 和创建秒联合定位，禁止缺少分区键时退回跨月份搜索。 */
    public static LocalDateTime requireDetailSecond(Long id, LocalDateTime createTime) {
        if (id == null || createTime == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "日志 ID 和创建时间不能为空");
        }
        return createTime.withNano(0);
    }

    /** 接口精确到秒，日志保留小数秒。用下一秒作为排他上界，完整包含结束秒。 */
    public static LocalDateTime exclusiveEnd(LocalDateTime endTime) {
        return endTime == null ? null : endTime.plusSeconds(1);
    }

    /** 本人日志等受限入口只能收紧时间范围，不能被客户端传入的更早时间放宽。 */
    public static LocalDateTime resolveRestrictedBeginTime(
            LocalDateTime requestedBeginTime, LocalDateTime restrictedBeginTime) {
        if (restrictedBeginTime == null) {
            return requestedBeginTime;
        }
        if (requestedBeginTime == null || requestedBeginTime.isBefore(restrictedBeginTime)) {
            return restrictedBeginTime;
        }
        return requestedBeginTime;
    }
}
