package sm.system.time;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.Locale;
import java.util.regex.Pattern;

/** 平台无偏移日期时间统一使用北京时间。 */
public final class BusinessTime {
    public static final String ZONE_NAME = "Asia/Shanghai";
    public static final ZoneId ZONE = ZoneId.of(ZONE_NAME);

    private static final Pattern LOCAL = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}[T ][0-9]{2}:[0-9]{2}(:[0-9]{2}(\\.[0-9]{1,9})?)?");
    private static final DateTimeFormatter FORMAT = new DateTimeFormatterBuilder()
            .appendPattern("uuuu-MM-dd HH:mm:ss")
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .toFormatter(Locale.ROOT);

    private BusinessTime() {
    }

    /** 页面使用空格，业务对象和公式还可能提供 ISO 本地时间。只接受无偏移值，保留源精度。 */
    public static LocalDateTime parse(String value) {
        if (!LOCAL.matcher(value).matches() || value.startsWith("0000")) {
            throw new DateTimeParseException("请填写北京时间", value, 0);
        }
        return LocalDateTime.parse(value.replace(' ', 'T'));
    }

    public static String format(LocalDateTime value) {
        return FORMAT.format(value);
    }
}
