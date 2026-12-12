package sm.domain.sys.base.login.constant;

import java.util.Set;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 登录保护系统内置参数编码。参数值和允许范围由系统参数描述统一维护。 */
public final class LoginProtectionParam {
    public static final String CAPTCHA_CHALLENGE_EXPIRE_SECONDS = "LOGIN_CAPTCHA_CHALLENGE_EXPIRE_SECONDS";
    public static final String CAPTCHA_TICKET_EXPIRE_SECONDS = "LOGIN_CAPTCHA_TICKET_EXPIRE_SECONDS";
    public static final String CAPTCHA_MIN_INTERVAL_MILLIS = "LOGIN_CAPTCHA_MIN_INTERVAL_MILLIS";
    public static final String CAPTCHA_IP_MAX_PER_MINUTE = "LOGIN_CAPTCHA_IP_MAX_PER_MINUTE";
    public static final String FAILURE_WINDOW_MINUTES = "LOGIN_FAILURE_WINDOW_MINUTES";
    public static final String ACCOUNT_MAX_FAILURES = "LOGIN_ACCOUNT_MAX_FAILURES";
    public static final String ACCOUNT_BLOCK_SECONDS = "LOGIN_ACCOUNT_BLOCK_SECONDS";
    public static final String IP_MAX_FAILURES = "LOGIN_IP_MAX_FAILURES";
    public static final String IP_BLOCK_MINUTES = "LOGIN_IP_BLOCK_MINUTES";
    public static final String ACCOUNT_IP_MAX_FAILURES = "LOGIN_ACCOUNT_IP_MAX_FAILURES";
    public static final String ACCOUNT_IP_BLOCK_MINUTES = "LOGIN_ACCOUNT_IP_BLOCK_MINUTES";
    public static final String PASSWORD_EMAIL_CODE_EXPIRE_MINUTES = "PASSWORD_EMAIL_CODE_EXPIRE_MINUTES";
    public static final String PASSWORD_EMAIL_CODE_RESEND_SECONDS = "PASSWORD_EMAIL_CODE_RESEND_SECONDS";
    public static final String PASSWORD_EMAIL_CODE_MAX_ATTEMPTS = "PASSWORD_EMAIL_CODE_MAX_ATTEMPTS";

    private static final Set<String> POSITIVE_INTEGERS = Set.of(
            CAPTCHA_CHALLENGE_EXPIRE_SECONDS, CAPTCHA_TICKET_EXPIRE_SECONDS,
            CAPTCHA_MIN_INTERVAL_MILLIS, CAPTCHA_IP_MAX_PER_MINUTE, FAILURE_WINDOW_MINUTES,
            ACCOUNT_MAX_FAILURES, ACCOUNT_BLOCK_SECONDS, IP_MAX_FAILURES, IP_BLOCK_MINUTES,
            ACCOUNT_IP_MAX_FAILURES, ACCOUNT_IP_BLOCK_MINUTES, PASSWORD_EMAIL_CODE_EXPIRE_MINUTES,
            PASSWORD_EMAIL_CODE_RESEND_SECONDS, PASSWORD_EMAIL_CODE_MAX_ATTEMPTS);

    private LoginProtectionParam() {
    }

    /** 与读取端共用数值约束，只有已知的登录保护内置参数受限。 */
    public static void validateBeforeSave(String number, String rawValue) {
        if (!POSITIVE_INTEGERS.contains(number)) {
            return;
        }
        Integer value;
        try {
            value = Integer.valueOf(rawValue == null ? "" : rawValue.trim());
        } catch (NumberFormatException exception) {
            value = null;
        }
        requirePositive(number, value, ResultEnum.PARAM_ERROR);
    }

    public static int requirePositive(String number, Integer value, ResultEnum error) {
        if (value == null || value <= 0) {
            throw new BizException(error, "登录保护参数 " + number + " 必须为正整数");
        }
        return value;
    }
}
