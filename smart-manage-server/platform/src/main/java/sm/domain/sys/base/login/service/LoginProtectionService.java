package sm.domain.sys.base.login.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.IntSupplier;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import sm.domain.sys.base.login.constant.LoginProtectionParam;
import sm.domain.sys.base.sysparam.model.BuiltinIntegerParameter;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 登录防滥用状态协调器。
 *
 * <p>所有状态保存在共享 Redis。账号和 IP 仅以摘要进入 Key，避免缓存管理和诊断输出直接暴露身份。</p>
 */
@Component
@RequiredArgsConstructor
class LoginProtectionService {
    private static final String KEY_PREFIX = "sys:base:login-protection:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final SysParamService sysParamService;
    private final LoginRedisAccessor loginRedisAccessor;

    /** 挑战有效期与限流共用一次参数读取，仍在拼图生成成功后、写入 Redis 前校验。 */
    record PreparedChallenge(int intervalMillis, IntSupplier expireSeconds) {
    }

    public PreparedChallenge prepareChallenge(String username, String clientIp) {
        IdentityKeys identity = identity(username, clientIp);
        assertNotBlocked(identity);

        var parameters = sysParamService.integerSnapshot();
        int intervalMillis = requiredPositiveInt(parameters, LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS);
        Boolean intervalAccepted = redisTemplate.opsForValue().setIfAbsent(
                KEY_PREFIX + "captcha-interval:" + identity.ipDigest(), "1", intervalMillis, TimeUnit.MILLISECONDS);
        if (!Boolean.TRUE.equals(intervalAccepted)) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "验证码获取过于频繁");
        }

        int maxPerMinute = requiredPositiveInt(parameters, LoginProtectionParam.CAPTCHA_IP_MAX_PER_MINUTE);
        long count = incrementWithWindow(
                KEY_PREFIX + "captcha-minute:" + identity.ipDigest(), 1, TimeUnit.MINUTES);
        if (count > maxPerMinute) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "验证码获取过于频繁");
        }
        return new PreparedChallenge(intervalMillis,
                () -> requiredPositiveInt(parameters, LoginProtectionParam.CAPTCHA_CHALLENGE_EXPIRE_SECONDS));
    }

    public String issueCaptchaTicket(String username) {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        String ticket = HexFormat.of().formatHex(randomBytes);
        int expireSeconds = requiredPositiveInt(sysParamService::getInt, LoginProtectionParam.CAPTCHA_TICKET_EXPIRE_SECONDS);
        redisTemplate.opsForValue().set(ticketKey(ticket), captchaIdentityDigest(username), expireSeconds, TimeUnit.SECONDS);
        return ticket;
    }

    public void consumeCaptchaTicket(String username, String clientIp, String ticket) {
        IdentityKeys identity = identity(username, clientIp);
        assertNotBlocked(identity);
        String boundAccount = loginRedisAccessor.getAndDelete(ticketKey(ticket));
        if (boundAccount == null) {
            throw new BizException(ResultEnum.CAPTCHA_EXPIRE, "滑块验证已失效，请重新验证");
        }
        if (!captchaIdentityDigest(username).equals(boundAccount)) {
            throw new BizException(ResultEnum.CAPTCHA_ERROR, "滑块验证与当前账号不匹配");
        }
    }

    public void recordAuthenticationFailure(String username, String clientIp) {
        IdentityKeys identity = identity(username, clientIp);
        // 一次失败使用同一组阈值。未达到阈值的维度无需解析封禁时长。
        var parameters = sysParamService.integerSnapshot();
        int windowMinutes = requiredPositiveInt(parameters, LoginProtectionParam.FAILURE_WINDOW_MINUTES);

        long accountFailures = incrementWithWindow(accountCounterKey(identity), windowMinutes, TimeUnit.MINUTES);
        if (accountFailures >= requiredPositiveInt(parameters, LoginProtectionParam.ACCOUNT_MAX_FAILURES)) {
            int blockSeconds = requiredPositiveInt(parameters, LoginProtectionParam.ACCOUNT_BLOCK_SECONDS);
            redisTemplate.opsForValue().set(accountBlockKey(identity), "1", blockSeconds, TimeUnit.SECONDS);
        }

        long ipFailures = incrementWithWindow(ipCounterKey(identity), windowMinutes, TimeUnit.MINUTES);
        if (ipFailures >= requiredPositiveInt(parameters, LoginProtectionParam.IP_MAX_FAILURES)) {
            int blockMinutes = requiredPositiveInt(parameters, LoginProtectionParam.IP_BLOCK_MINUTES);
            redisTemplate.opsForValue().set(ipBlockKey(identity), "1", blockMinutes, TimeUnit.MINUTES);
        }

        long pairFailures = incrementWithWindow(pairCounterKey(identity), windowMinutes, TimeUnit.MINUTES);
        if (pairFailures >= requiredPositiveInt(parameters, LoginProtectionParam.ACCOUNT_IP_MAX_FAILURES)) {
            int blockMinutes = requiredPositiveInt(parameters, LoginProtectionParam.ACCOUNT_IP_BLOCK_MINUTES);
            redisTemplate.opsForValue().set(pairBlockKey(identity), "1", blockMinutes, TimeUnit.MINUTES);
        }
    }

    public void clearAfterSuccess(String username, String clientIp) {
        IdentityKeys identity = identity(username, clientIp);
        redisTemplate.delete(List.of(
                accountCounterKey(identity),
                accountBlockKey(identity),
                pairCounterKey(identity),
                pairBlockKey(identity)));
        // IP 维度反映来源整体风险，登录成功后仍按窗口自然过期。
    }

    public void assertLoginAllowed(String accountIdentity, String clientIp) {
        assertNotBlocked(identity(accountIdentity, clientIp));
    }

    private void assertNotBlocked(IdentityKeys identity) {
        if (Boolean.TRUE.equals(redisTemplate.hasKey(pairBlockKey(identity)))) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "当前账号和网络登录失败次数过多");
        }
        if (Boolean.TRUE.equals(redisTemplate.hasKey(ipBlockKey(identity)))) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "当前网络登录请求过多");
        }
        if (Boolean.TRUE.equals(redisTemplate.hasKey(accountBlockKey(identity)))) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "当前账号登录失败次数过多");
        }
    }

    private long incrementWithWindow(String key, int duration, TimeUnit timeUnit) {
        Long count = loginRedisAccessor.incrementWithWindow(key, timeUnit.toSeconds(duration));
        if (count == null) {
            throw new BizException(ResultEnum.SERVER_ERROR, "认证服务暂不可用");
        }
        return count;
    }

    private IdentityKeys identity(String username, String clientIp) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(clientIp)) {
            throw new BizException(ResultEnum.SERVER_ERROR, "无法建立登录保护上下文");
        }
        return new IdentityKeys(digest(username.trim().toLowerCase(Locale.ROOT)), digest(clientIp.trim()));
    }

    /** 挑战和票据按实际登录标识绑定，只有邮箱忽略大小写。限流摘要保留原有规则。 */
    static String captchaIdentityDigest(String username) {
        String value = username.trim();
        return digest(value.contains("@") ? value.toLowerCase(Locale.ROOT) : value);
    }

    private static String digest(String value) {
        try {
            MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(messageDigest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("运行环境缺少 SHA-256", exception);
        }
    }

    private static int requiredPositiveInt(Function<String, Integer> parameters, String number) {
        return BuiltinIntegerParameter.find(number).read(parameters);
    }

    private String ticketKey(String ticket) {
        // 旧票据将用户名统一转为小写，无法还原签发时的准确标识。
        return KEY_PREFIX + "captcha-ticket:v2:" + ticket;
    }

    private String accountCounterKey(IdentityKeys identity) {
        return KEY_PREFIX + "account-failures:" + identity.accountDigest();
    }

    private String accountBlockKey(IdentityKeys identity) {
        return KEY_PREFIX + "account-block:" + identity.accountDigest();
    }

    private String ipCounterKey(IdentityKeys identity) {
        return KEY_PREFIX + "ip-failures:" + identity.ipDigest();
    }

    private String ipBlockKey(IdentityKeys identity) {
        return KEY_PREFIX + "ip-block:" + identity.ipDigest();
    }

    private String pairCounterKey(IdentityKeys identity) {
        return KEY_PREFIX + "pair-failures:" + identity.accountDigest() + ":" + identity.ipDigest();
    }

    private String pairBlockKey(IdentityKeys identity) {
        return KEY_PREFIX + "pair-block:" + identity.accountDigest() + ":" + identity.ipDigest();
    }

    private record IdentityKeys(String accountDigest, String ipDigest) {
    }
}
