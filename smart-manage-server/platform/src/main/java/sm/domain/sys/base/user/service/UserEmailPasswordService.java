package sm.domain.sys.base.user.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import sm.domain.sys.base.common.constant.UserConstant;
import sm.domain.sys.base.common.helper.UserCacheInvalidator;
import sm.domain.sys.base.login.constant.LoginProtectionParam;
import sm.domain.sys.base.sysparam.model.BuiltinIntegerParameter;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.UserCredentialSnapshot;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.message.email.contract.SensitiveEmailNotificationCommand;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.security.crypto.BrowserPasswordCipher;
import sm.system.security.crypto.Sm2CiphertextException;

/** 邮箱验证码改密边界，公开找回和当前用户改密共享同一套一次性消费规则。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserEmailPasswordService {
    public static final String GENERIC_SEND_MESSAGE = "如果账号存在且已绑定邮箱，验证码将发送到该邮箱";
    private static final String KEY_PREFIX = "sys:base:email-password:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    // 签发批次与验证码摘要共享同一失效时间；替换、消费和尝试超限时同时作废。
    private static final DefaultRedisScript<Long> ISSUE_SCRIPT = new DefaultRedisScript<>("""
            if not redis.call('SET', KEYS[3], ARGV[2], 'NX', 'EX', ARGV[4]) then return 0 end
            redis.call('HSET', KEYS[1], 'digest', ARGV[1], 'issuance', ARGV[2])
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);
    // 较早提交的入队请求失败时，不得清空之后成功签发的新验证码及其限流状态。
    private static final DefaultRedisScript<Long> REVOKE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'issuance') ~= ARGV[1] then return 0 end
            redis.call('DEL', KEYS[1], KEYS[2])
            if redis.call('GET', KEYS[3]) == ARGV[1] then redis.call('DEL', KEYS[3]) end
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> VERIFY_SCRIPT = new DefaultRedisScript<>("""
            local expected = redis.call('HGET', KEYS[1], 'digest')
            if not expected then return -1 end
            if expected == ARGV[1] then
                redis.call('DEL', KEYS[1], KEYS[2])
                return 1
            end
            local attempts = redis.call('INCR', KEYS[2])
            if attempts == 1 then redis.call('EXPIRE', KEYS[2], ARGV[3]) end
            if attempts >= tonumber(ARGV[2]) then redis.call('DEL', KEYS[1], KEYS[2]) end
            return 0
            """, Long.class);

    private final UserMapper userMapper;
    private final UserTxService txService;
    private final EmailNotificationSender emailNotificationSender;
    private final StringRedisTemplate redisTemplate;
    private final SysParamService sysParamService;
    private final CurrentUserContext currentUserContext;
    private final BrowserPasswordCipher browserPasswordCipher;
    private final UserCacheInvalidator userCacheInvalidator;
    private final UserAuthenticationService userAuthenticationService;

    public void requestPublicCode(String email) {
        String normalizedEmail = normalizeEmail(email);
        UserEntity user = findEligibleByEmail(normalizedEmail);
        // 限流或验证码存储发生故障时，公开入口也不能暴露邮箱是否已绑定。
        try {
            if (user == null) {
                reserveUnknownRequest(normalizedEmail);
                return;
            }
            issueAndSend(snapshot(user), normalizedEmail, "recovery");
        } catch (RuntimeException exception) {
            log.warn("密码找回验证码邮件创建失败");
        }
    }

    public void resetPublicPassword(String email, String code, String encryptedNewPassword) {
        UserEntity user = findEligibleByEmail(normalizeEmail(email));
        if (user == null) {
            throw new BizException(ResultEnum.CAPTCHA_ERROR, "邮箱验证码无效或已过期");
        }
        UserCredentialSnapshot snapshot = snapshot(user);
        if (!consumeCode("recovery", snapshot, code)) {
            throw new BizException(ResultEnum.CAPTCHA_ERROR, "邮箱验证码无效或已过期");
        }
        String newPassword = decryptNewPassword(encryptedNewPassword);
        txService.updatePasswordByVerifiedEmail(snapshot, newPassword);
        userCacheInvalidator.tryRefreshUsers(List.of(user.getId()));
    }

    public void requestCurrentCode() {
        UserEntity user = requireCurrentEligibleUser();
        issueAndSend(snapshot(user), user.getEmail(), "current");
    }

    @BizLog(value = "通过邮箱验证码修改个人密码", recordRequest = false, recordResponse = false)
    public void changeCurrentPassword(String code, String encryptedNewPassword) {
        UserEntity user = requireCurrentEligibleUser();
        UserCredentialSnapshot snapshot = snapshot(user);
        if (!consumeCode("current", snapshot, code)) {
            throw new BizException(ResultEnum.CAPTCHA_ERROR, "邮箱验证码无效或已过期");
        }
        String newPassword = decryptNewPassword(encryptedNewPassword);
        txService.updatePasswordByVerifiedEmail(snapshot, newPassword);
        userCacheInvalidator.tryRefreshUsers(List.of(user.getId()));
    }

    public void requestEmailBinding(String encryptedPassword, String email) {
        Long userId = currentUserContext.getUserId();
        // 先固定凭据快照，再验证密码；不能拿旧密码的验证结果为后来的新代际签发证明。
        UserCredentialSnapshot snapshot = snapshot(requireEnabledUser(userId));
        String password;
        try {
            password = browserPasswordCipher.decrypt(encryptedPassword);
        } catch (Sm2CiphertextException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "密码加密数据无效");
        }
        if (!userAuthenticationService.verifyCurrentPassword(userId, password)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "密码不正确");
        }
        String normalizedEmail = normalizeEmail(email);
        UserEntity occupied = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getEmail, normalizedEmail)
                .ne(UserEntity::getId, userId));
        if (occupied != null) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "邮箱已被其他账号使用");
        }
        issueAndSend(snapshot, normalizedEmail, "bind:" + digest(normalizedEmail));
    }

    @BizLog(value = "验证并绑定个人邮箱", recordRequest = false, recordResponse = false)
    public void bindCurrentEmail(String email, String code) {
        Long userId = currentUserContext.getUserId();
        UserCredentialSnapshot snapshot = snapshot(requireEnabledUser(userId));
        String normalizedEmail = normalizeEmail(email);
        if (!consumeCode("bind:" + digest(normalizedEmail), snapshot, code)) {
            throw new BizException(ResultEnum.CAPTCHA_ERROR, "邮箱验证码无效或已过期");
        }
        txService.bindVerifiedEmail(snapshot, normalizedEmail);
        userCacheInvalidator.tryRefreshUsers(List.of(userId));
    }

    void issueRegistrationCode(String email) {
        issueAndSend("registration:" + digest(email), email, "注册", "security.registration-code", "registration");
    }

    boolean consumeRegistrationCode(String email, String code) {
        return consumeCode("registration:" + digest(email), code);
    }

    private void issueAndSend(UserCredentialSnapshot snapshot, String email, String purpose) {
        String scope = (purpose.startsWith("bind:") ? "bind" : purpose) + ":" + snapshot.userId();
        issueAndSend(namespace(purpose, snapshot), email, "密码", "security.password-code", scope);
    }

    private void issueAndSend(String namespace, String email, String label, String scene, String scope) {
        int resendSeconds = positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_RESEND_SECONDS);
        int expireMinutes = positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_EXPIRE_MINUTES);
        String code = String.format(Locale.ROOT, "%06d", SECURE_RANDOM.nextInt(1_000_000));
        String issuance = scene + ":" + UUID.randomUUID();
        LocalDateTime validUntil = LocalDateTime.now().plusMinutes(expireMinutes);
        List<String> keys = codeKeys(namespace);
        if (!Long.valueOf(1L).equals(redisTemplate.execute(ISSUE_SCRIPT, keys,
                digest(code), issuance, String.valueOf(expireMinutes * 60L), String.valueOf(resendSeconds)))) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "邮箱验证码发送过于频繁");
        }
        String subject = "Smart Manage " + label + "验证码";
        String text = "你的验证码是 " + code + "，" + expireMinutes + " 分钟内有效。请勿向任何人泄露。";
        String html = "<p>你的验证码是：<strong>" + code + "</strong></p><p>验证码 "
                + expireMinutes + " 分钟内有效，请勿向任何人泄露。</p>";
        try {
            emailNotificationSender.enqueueSensitive(new SensitiveEmailNotificationCommand(
                    scene, issuance, List.of(email), subject, html, text, validUntil, scope));
        } catch (RuntimeException exception) {
            redisTemplate.execute(REVOKE_SCRIPT, keys, issuance);
            throw exception;
        }
    }

    private boolean consumeCode(String purpose, UserCredentialSnapshot snapshot, String code) {
        return consumeCode(namespace(purpose, snapshot), code);
    }

    private boolean consumeCode(String namespace, String code) {
        int maxAttempts = positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_MAX_ATTEMPTS);
        long expireSeconds = positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_EXPIRE_MINUTES) * 60L;
        Long result = redisTemplate.execute(VERIFY_SCRIPT,
                codeKeys(namespace).subList(0, 2),
                digest(code), String.valueOf(maxAttempts), String.valueOf(expireSeconds));
        return Long.valueOf(1L).equals(result);
    }

    private UserEntity findEligibleByEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return null;
        }
        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getEmail, email));
        if (user == null || user.getEmailVerifiedAt() == null || !Boolean.TRUE.equals(user.getEnabled())
                || UserConstant.SUPER_ADMIN.equals(user.getUsername())) {
            return null;
        }
        return user;
    }

    private UserEntity requireCurrentEligibleUser() {
        UserEntity user = userMapper.selectById(currentUserContext.getUserId());
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
            throw new BizException(ResultEnum.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        if (UserConstant.SUPER_ADMIN.equals(user.getUsername())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "超级管理员不允许通过邮箱修改密码");
        }
        if (!StringUtils.hasText(user.getEmail()) || user.getEmailVerifiedAt() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "当前账号尚未绑定已验证邮箱");
        }
        return user;
    }

    private String decryptNewPassword(String encryptedPassword) {
        try {
            String password = browserPasswordCipher.decrypt(encryptedPassword);
            return password;
        } catch (Sm2CiphertextException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "密码加密数据无效");
        }
    }

    private UserEntity requireEnabledUser(Long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
            throw new BizException(ResultEnum.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        return user;
    }

    private void reserveUnknownRequest(String email) {
        int resendSeconds = positive(LoginProtectionParam.PASSWORD_EMAIL_CODE_RESEND_SECONDS);
        redisTemplate.opsForValue().setIfAbsent(KEY_PREFIX + "unknown:" + digest(email), "1",
                resendSeconds, TimeUnit.SECONDS);
    }

    private int positive(String number) {
        return BuiltinIntegerParameter.find(number).read(sysParamService::getInt);
    }

    static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("运行环境缺少 SHA-256", exception);
        }
    }

    static UserCredentialSnapshot snapshot(UserEntity user) {
        return new UserCredentialSnapshot(user.getId(), user.getEmail(), user.getCredentialGeneration());
    }

    static List<String> codeKeys(String namespace) {
        // 同一签发范围的三个键固定在同一 Redis 槽，Lua 可原子更新。
        String prefix = KEY_PREFIX + "{" + namespace + "}:";
        return List.of(prefix + "code", prefix + "attempt", prefix + "resend");
    }

    /** 三种验证码状态共享签发快照命名空间；Redis key 不包含邮箱明文。 */
    static String namespace(String purpose, UserCredentialSnapshot snapshot) {
        return "v2:" + purpose + ":" + snapshot.userId() + ":" + snapshot.generation() + ":"
                + digest(java.util.Objects.toString(snapshot.email(), ""));
    }
}
