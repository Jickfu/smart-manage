package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Component;

/** 告警指标统一展示格式；数据库和状态机继续使用原始标准值。 */
@Component
class MonitorMetricValueFormatter {
    String format(BigDecimal value, String valueKind, String displayUnit) {
        if (value == null) {
            return "-";
        }
        // 按入库精度保留有效位，避免告警和恢复时将相邻阈值显示为相同数字。
        BigDecimal stored = value.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
        return switch (valueKind) {
            case "RATIO" -> stored.movePointRight(2).toPlainString() + "%";
            case "BOOLEAN" -> value.compareTo(BigDecimal.ZERO) > 0 ? "异常" : "正常";
            case "COUNT" -> stored.toPlainString() + " 个";
            default -> stored.toPlainString() + unit(displayUnit);
        };
    }

    private String unit(String value) {
        return value == null || value.isBlank() ? "" : " " + value;
    }
}
