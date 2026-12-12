package sm.domain.sys.base.numberrule.model;

public enum NumberResetPeriod {
    NEVER, YEAR, MONTH, DAY;

    /** 流水分段键和格式段精度校验共用同一日期模式。 */
    public String datePattern() {
        return switch (this) {
            case NEVER -> "";
            case YEAR -> "yyyy";
            case MONTH -> "yyyyMM";
            case DAY -> "yyyyMMdd";
        };
    }
}
