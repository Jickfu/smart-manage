package sm.domain.sys.base.motto.model;

import java.time.LocalTime;

/** 箴言维护与头像查询共用的时段编码。 */
public enum MottoPeriod {
    MORNING, NOON, AFTERNOON, EVENING;

    public static boolean isValid(String code) {
        for (MottoPeriod period : values()) {
            if (period.name().equals(code)) {
                return true;
            }
        }
        return false;
    }

    public static MottoPeriod at(LocalTime time) {
        int hour = time.getHour();
        // 晚上跨越午夜，次日 05:00 起进入上午。
        if (hour < 5 || hour >= 18) {
            return EVENING;
        }
        if (hour < 11) {
            return MORNING;
        }
        return hour < 14 ? NOON : AFTERNOON;
    }
}
