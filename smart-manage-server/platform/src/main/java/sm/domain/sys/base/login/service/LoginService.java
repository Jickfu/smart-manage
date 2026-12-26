package sm.domain.sys.base.login.service;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import sm.domain.sys.base.common.constant.BaseRedisKey;
import sm.domain.sys.base.login.model.form.CaptchaChallengeForm;
import sm.domain.sys.base.login.model.form.CaptchaVerifyForm;
import sm.domain.sys.base.login.model.form.EmailPasswordCodeRequestForm;
import sm.domain.sys.base.login.model.form.EmailPasswordResetForm;
import sm.domain.sys.base.login.model.form.LoginForm;
import sm.domain.sys.base.login.model.form.PasswordChangeForm;
import sm.domain.sys.base.login.model.vo.CaptchaChallengeVO;
import sm.domain.sys.base.login.model.vo.CaptchaTicketVO;
import sm.domain.sys.base.login.model.vo.LoginVO;
import sm.domain.sys.base.login.model.vo.SessionVO;
import sm.domain.sys.base.user.service.UserAuthenticationService;
import sm.domain.sys.base.user.service.UserEmailPasswordService;
import sm.domain.sys.base.user.service.UserProfileService;
import sm.domain.sys.monitor.common.service.LogWriteService;
import sm.domain.sys.monitor.loginlog.constant.LoginEventType;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.CsrfTokenManager;
import sm.system.security.crypto.BrowserPasswordCipher;
import sm.system.security.crypto.Sm2CiphertextException;
import sm.system.util.ServletUtil;
import sm.system.web.ClientIpResolver;

/**
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class LoginService {
    private static final long PASSWORD_CHANGE_TICKET_MINUTES = 5;
    private final UserAuthenticationService userAuthenticationService;
    private final UserProfileService userProfileService;
    private final UserSessionService userSessionService;
    private final LogWriteService logWriteService;
    private final StringRedisTemplate redisTemplate;
    private final ClientIpResolver clientIpResolver;
    private final TemporaryLoginService temporaryLoginService;
    private final CsrfTokenManager csrfTokenManager;
    private final SliderCaptchaGateway sliderCaptchaGateway;
    private final LoginProtectionService loginProtectionService;
    private final LoginRedisAccessor loginRedisAccessor;
    private final BrowserPasswordCipher browserPasswordCipher;
    private final UserEmailPasswordService userEmailPasswordService;

    /** 登录前只公开经过启动校验的公钥，不返回任何私钥配置。 */
    public String passwordPublicKey() {
        return browserPasswordCipher.publicKey();
    }

    public SessionVO session() {
        return new SessionVO(userProfileService.current(), csrfTokenManager.getCurrentToken());
    }

    public LoginVO login(LoginForm form) {
        String clientIp = clientIpResolver.resolveCurrentRequest();
        loginProtectionService.consumeCaptchaTicket(form.getUsername(), clientIp, form.getCaptchaTicket());
        String accountIdentity = userAuthenticationService.protectionIdentity(form.getUsername());
        loginProtectionService.assertLoginAllowed(accountIdentity, clientIp);

        // SM2 解密前端密码
        String decryptedPassword;
        try {
            decryptedPassword = decryptLoginPayload(form.getPassword(), form.getUsername());
        } catch (BizException exception) {
            loginProtectionService.recordAuthenticationFailure(accountIdentity, clientIp);
            throw exception;
        }
        if (temporaryLoginService.supports(decryptedPassword)) {
            try {
                LoginVO login = temporaryLoginService.consume(form.getUsername(), decryptedPassword);
                loginProtectionService.clearAfterSuccess(accountIdentity, clientIp);
                return login;
            } catch (BizException exception) {
                loginProtectionService.recordAuthenticationFailure(accountIdentity, clientIp);
                writeLoginFailure(form.getUsername(), "用户名或密码错误");
                throw exception;
            }
        }
        var authentication = userAuthenticationService.authenticate(form.getUsername(), decryptedPassword);
        if (!authentication.successful()) {
            loginProtectionService.recordAuthenticationFailure(accountIdentity, clientIp);
            String publicMessage = credentialFailure(authentication.message())
                    ? "用户名或密码错误"
                    : authentication.message();
            LoginVO failed = new LoginVO(publicMessage);
            if (StringUtils.hasText(form.getUsername())) {
                writeLoginFailure(form.getUsername(), authentication.message());
            }
            return failed;
        }
        if (authentication.passwordReset()) {
            loginProtectionService.clearAfterSuccess(accountIdentity, clientIp);
            writePasswordChangeRequired(authentication, form.getUsername());
            String ticket = UUID.randomUUID().toString();
            redisTemplate.opsForValue().set(
                    BaseRedisKey.PASSWORD_CHANGE_TICKET + ticket,
                    "v2:" + authentication.userId() + ":" + authentication.credentialGeneration(),
                    PASSWORD_CHANGE_TICKET_MINUTES,
                    TimeUnit.MINUTES);
            LoginVO passwordReset = new LoginVO();
            passwordReset.setPasswordReset(true);
            passwordReset.setPasswordChangeTicket(ticket);
            return passwordReset;
        }
        LoginVO login = userSessionService.completeLogin(authentication, form.getUsername());
        loginProtectionService.clearAfterSuccess(accountIdentity, clientIp);
        return login;
    }

    public CaptchaChallengeVO createCaptchaChallenge(CaptchaChallengeForm form) {
        String clientIp = clientIpResolver.resolveCurrentRequest();
        int intervalMillis = loginProtectionService.prepareChallenge(form.getUsername(), clientIp);
        CaptchaChallengeVO challenge = sliderCaptchaGateway.createChallenge(form.getUsername());
        challenge.setMinIntervalMillis(intervalMillis);
        return challenge;
    }

    public CaptchaTicketVO verifyCaptcha(CaptchaVerifyForm form) {
        if (!sliderCaptchaGateway.verify(form.getUsername(), form.getChallengeId(), form.getTrack())) {
            throw new BizException(ResultEnum.CAPTCHA_ERROR, "滑块位置或轨迹校验失败");
        }
        return new CaptchaTicketVO(loginProtectionService.issueCaptchaTicket(form.getUsername()));
    }

    public String consumeRegistrationCaptcha(String email, String ticket) {
        String clientIp = clientIpResolver.resolveCurrentRequest();
        loginProtectionService.consumeCaptchaTicket(email, clientIp, ticket);
        return clientIp;
    }

    public void requestEmailPasswordCode(EmailPasswordCodeRequestForm form) {
        String clientIp = clientIpResolver.resolveCurrentRequest();
        loginProtectionService.consumeCaptchaTicket(form.getEmail(), clientIp, form.getCaptchaTicket());
        userEmailPasswordService.requestPublicCode(form.getEmail());
    }

    public void resetPasswordByEmail(EmailPasswordResetForm form) {
        userEmailPasswordService.resetPublicPassword(form.getEmail(), form.getCode(), form.getNewPassword());
    }

    /**
     * 一次性凭证先原子取出再修改密码；无论后续成功与否都不能重放。
     */
    public void changePassword(PasswordChangeForm form) {
        // 先验证并解密请求，再消费一次性凭证，避免畸形密文无意义地作废合法凭证。
        String newPassword = decryptLoginPayload(form.getNewPassword(), null);
        String userIdValue = loginRedisAccessor.getAndDelete(
                BaseRedisKey.PASSWORD_CHANGE_TICKET + form.getTicket());
        if (userIdValue == null) {
            throw new BizException(ResultEnum.UNAUTHORIZED, "改密凭证已失效，请重新登录");
        }
        // 旧格式票据或畸形状态不允许回退到仅按用户ID改密。
        String[] ticketParts = userIdValue.split(":", -1);
        try {
            if (ticketParts.length != 3 || !"v2".equals(ticketParts[0])) {
                throw new NumberFormatException();
            }
            long userId = Long.parseLong(ticketParts[1]);
            long generation = Long.parseLong(ticketParts[2]);
            if (userId <= 0 || generation < 0) {
                throw new NumberFormatException();
            }
            userAuthenticationService.changeResetPassword(userId, generation, newPassword);
        } catch (NumberFormatException exception) {
            throw new BizException(ResultEnum.UNAUTHORIZED, "改密凭证已失效，请重新登录");
        }
    }

    private String decryptLoginPayload(String ciphertext, String username) {
        try {
            return browserPasswordCipher.decrypt(ciphertext);
        } catch (Sm2CiphertextException exception) {
            log.warn("登录请求 SM2 密文无效: {}", exception.getMessage());
            if (StringUtils.hasText(username)) {
                writeLoginFailure(username, "登录加密数据无效");
            }
            throw new BizException(ResultEnum.PARAM_ERROR, "登录数据无效，请刷新页面后重试");
        }
    }

    private void writeLoginFailure(String username, String message) {
        RequestMeta requestMeta = requestMeta();
        logWriteService.writeLoginFailed(username, message, requestMeta.ip(), requestMeta.userAgent());
    }

    private void writePasswordChangeRequired(sm.domain.sys.base.user.model.vo.UserAuthentication authentication, String loginIdentifier) {
        RequestMeta requestMeta = requestMeta();
        logWriteService.writeAuthenticationEvent(authentication.userId(), loginIdentifier,
                authentication.name(), LoginEventType.PASSWORD_CHANGE_REQUIRED, true, null,
                requestMeta.ip(), requestMeta.userAgent());
    }

    private RequestMeta requestMeta() {
        String ip = null;
        String userAgent = null;
        try {
            ip = clientIpResolver.resolveCurrentRequest();
            userAgent = ServletUtil.getRequest().getHeader("User-Agent");
        } catch (Exception exception) {
            log.warn("获取客户端IP/UA失败: {}", exception.getMessage());
        }
        return new RequestMeta(ip, userAgent);
    }

    private record RequestMeta(String ip, String userAgent) {
    }

    public void logout() {
        StpUtil.logout();
    }

    private boolean credentialFailure(String message) {
        return !StringUtils.hasText(message) || "用户名或密码错误".equals(message);
    }
}
