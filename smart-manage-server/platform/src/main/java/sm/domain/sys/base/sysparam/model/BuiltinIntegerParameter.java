package sm.domain.sys.base.sysparam.model;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import sm.domain.sys.base.login.constant.LoginProtectionParam;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 平台内置整数参数。初始值用于恢复默认值，只有控制台允许留空后使用初始值。 */
public record BuiltinIntegerParameter(String number, int defaultValue, String unit, int minimum, int maximum,
        boolean zeroDisables, boolean blankUsesDefault) {
    public static final BuiltinIntegerParameter SQL_MAX_ROWS = console("SQL_CONSOLE_MAX_ROWS", 1000, "行", 1, 5000);
    public static final BuiltinIntegerParameter SCRIPT_TIMEOUT = console("SCRIPT_CONSOLE_TIMEOUT_SECONDS", 30, "秒", 1, 300);
    public static final BuiltinIntegerParameter SCRIPT_MAX_SOURCE = console("SCRIPT_CONSOLE_MAX_SOURCE_LENGTH", 100000, "字符", 1000, 1000000);
    public static final BuiltinIntegerParameter SCRIPT_MAX_OUTPUT = console("SCRIPT_CONSOLE_MAX_OUTPUT_LENGTH", 100000, "字符", 1000, 1000000);
    // 浏览器定时器以有符号 32 位毫秒计时，避免大值溢出后形成高频请求。
    public static final BuiltinIntegerParameter INBOX_INTERVAL = new BuiltinIntegerParameter(
            "INBOX_POLL_INTERVAL_SECONDS", 60, "秒", 10, Integer.MAX_VALUE / 1000, true, false);

    private static final Map<String, BuiltinIntegerParameter> PARAMETERS = List.of(
            SQL_MAX_ROWS, SCRIPT_TIMEOUT, SCRIPT_MAX_SOURCE, SCRIPT_MAX_OUTPUT, INBOX_INTERVAL,
            positive(LoginProtectionParam.CAPTCHA_CHALLENGE_EXPIRE_SECONDS, 120, "秒"),
            positive(LoginProtectionParam.CAPTCHA_TICKET_EXPIRE_SECONDS, 90, "秒"),
            positive(LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS, 1000, "毫秒"),
            positive(LoginProtectionParam.CAPTCHA_IP_MAX_PER_MINUTE, 10, "次/分钟"),
            positive(LoginProtectionParam.FAILURE_WINDOW_MINUTES, 10, "分钟"),
            positive(LoginProtectionParam.ACCOUNT_MAX_FAILURES, 10, "次"),
            positive(LoginProtectionParam.ACCOUNT_BLOCK_SECONDS, 60, "秒"),
            positive(LoginProtectionParam.IP_MAX_FAILURES, 30, "次"),
            positive(LoginProtectionParam.IP_BLOCK_MINUTES, 5, "分钟"),
            positive(LoginProtectionParam.ACCOUNT_IP_MAX_FAILURES, 5, "次"),
            positive(LoginProtectionParam.ACCOUNT_IP_BLOCK_MINUTES, 10, "分钟"),
            positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_EXPIRE_MINUTES, 10, "分钟"),
            positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_RESEND_SECONDS, 60, "秒"),
            positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_MAX_ATTEMPTS, 5, "次"))
            .stream().collect(Collectors.toUnmodifiableMap(BuiltinIntegerParameter::number, Function.identity()));

    private static BuiltinIntegerParameter console(String number, int defaultValue, String unit, int minimum, int maximum) {
        return new BuiltinIntegerParameter(number, defaultValue, unit, minimum, maximum, false, true);
    }

    private static BuiltinIntegerParameter positive(String number, int defaultValue, String unit) {
        return new BuiltinIntegerParameter(number, defaultValue, unit, 1, Integer.MAX_VALUE, false, false);
    }

    public static BuiltinIntegerParameter find(String number) {
        return PARAMETERS.get(number);
    }

    public void validateBeforeSave(String rawValue) {
        Integer value = null;
        if (rawValue != null && !rawValue.isBlank()) {
            try {
                value = Integer.valueOf(rawValue.trim());
            } catch (NumberFormatException exception) {
                throw new BizException(ResultEnum.PARAM_ERROR, "系统参数 " + number + " 必须为有效整数");
            }
        }
        require(value, ResultEnum.PARAM_ERROR);
    }

    public int read(Function<String, Integer> reader) {
        return require(reader.apply(number), ResultEnum.CONFIG_ERROR);
    }

    private int require(Integer value, ResultEnum error) {
        if (value == null && blankUsesDefault) {
            return defaultValue;
        }
        if (value != null && ((zeroDisables && value == 0) || (value >= minimum && value <= maximum))) {
            return value;
        }
        String range = maximum == Integer.MAX_VALUE ? "正整数" : (zeroDisables ? "0（关闭）或" : "") + minimum + "～" + maximum + " 的整数";
        throw new BizException(error, "系统参数 " + number + " 必须为" + range);
    }
}
