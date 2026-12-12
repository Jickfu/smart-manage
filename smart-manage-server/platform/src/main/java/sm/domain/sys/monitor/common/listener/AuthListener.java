package sm.domain.sys.monitor.common.listener;

import jakarta.servlet.http.HttpServletRequest;

import cn.dev33.satoken.listener.SaTokenListener;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import sm.domain.sys.base.login.constant.LoginAuditConstant;
import sm.domain.sys.base.user.model.UserCacheSnapshot;
import sm.domain.sys.base.user.service.UserCacheAccessor;
import sm.domain.sys.monitor.common.service.LogWriteService;
import sm.domain.sys.monitor.loginlog.constant.LoginEventType;
import sm.domain.sys.monitor.loginlog.model.entity.LoginLogEntity;
import sm.system.auth.SessionTerminationContext;
import sm.system.auth.SessionTerminationReason;
import sm.system.web.ClientIpResolver;

/**
 * Sa-Token 监听器 — 记录登录/登出日志
 *
 * @author Chekfu
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AuthListener implements SaTokenListener {
    private final LogWriteService logWriteService;
    private final UserCacheAccessor userCacheAccessor;
    private final ClientIpResolver clientIpResolver;

    /**
     * 登录
     */
    @Override
    public void doLogin(String loginType, Object loginId, String tokenValue, SaLoginParameter saLoginParameter) {
        try {
            LoginLogEntity loginLog = new LoginLogEntity();
            if (loginId != null) {
                try {
                    long uid = Long.parseLong(String.valueOf(loginId));
                    loginLog.setUserId(uid);
                    UserCacheSnapshot user = userCacheAccessor.requireUser(uid);
                    if (user != null) {
                        loginLog.setUsername(user.getUsername());
                        loginLog.setNickname(user.getName());
                    }
                } catch (Exception ignored) {
                }
            }
            // 登录参数由服务端会话入口写入，邮箱别名不应被用户缓存中的正式用户名覆盖。
            if (saLoginParameter.getTerminalExtra(LoginAuditConstant.LOGIN_IDENTIFIER) instanceof String loginIdentifier) {
                loginLog.setUsername(loginIdentifier);
            }
            loginLog.setEventType(LoginEventType.LOGIN_SUCCESS.name());
            loginLog.setSuccess(true);
            fillRequestMeta(loginLog);
            logWriteService.writeLogin(loginLog);
        } catch (Exception exception) {
            log.error(exception.getMessage(), exception);
        }
    }

    /**
     * 登出
     */
    @Override
    public void doLogout(String loginType, Object loginId, String tokenValue) {
        try {
            LoginLogEntity loginLog = new LoginLogEntity();
            if (loginId != null) {
                try {
                    long uid = Long.parseLong(String.valueOf(loginId));
                    loginLog.setUserId(uid);
                    UserCacheSnapshot user = userCacheAccessor.requireUser(uid);
                    if (user != null) {
                        loginLog.setUsername(user.getUsername());
                        loginLog.setNickname(user.getName());
                    }
                } catch (Exception ignored) {
                }
            }
            loginLog.setEventType(resolveLogoutEvent().name());
            loginLog.setSuccess(true);
            fillRequestMeta(loginLog);
            logWriteService.writeLogin(loginLog);
        } catch (Exception exception) {
            log.error(exception.getMessage(), exception);
        }
    }

    private LoginEventType resolveLogoutEvent() {
        SessionTerminationReason reason = SessionTerminationContext.current();
        return reason == null ? LoginEventType.LOGOUT : LoginEventType.valueOf(reason.name());
    }

    /**
     * 被踢下线
     */
    @Override
    public void doKickout(String loginType, Object loginId, String tokenValue) {
        writeSessionEvent(loginId, LoginEventType.SESSION_KICKED);
    }

    /**
     * 被顶替下线
     */
    @Override
    public void doReplaced(String loginType, Object loginId, String tokenValue) {
        writeSessionEvent(loginId, LoginEventType.SESSION_REPLACED);
    }

    /**
     * 封禁账号
     */
    @Override
    public void doDisable(String loginType, Object loginId, String service, int level, long disableTime) {
        writeSessionEvent(loginId, LoginEventType.ACCOUNT_DISABLED);
    }

    /**
     * 解封账号
     */
    @Override
    public void doUntieDisable(String loginType, Object loginId, String service) {
    }

    /**
     * 打开二级认证
     */
    @Override
    public void doOpenSafe(String loginType, String tokenValue, String service, long safeTime) {
    }

    /**
     * 关闭二级认证
     */
    @Override
    public void doCloseSafe(String loginType, String tokenValue, String service) {
    }

    /**
     * 创建Session
     */
    @Override
    public void doCreateSession(String id) {
    }

    /**
     * 注销Session
     */
    @Override
    public void doLogoutSession(String id) {
    }

    /**
     * Token续期
     */
    @Override
    public void doRenewTimeout(String tokenValue, Object loginId, String s1, long timeout) {
    }

    private void fillRequestMeta(LoginLogEntity loginLog) {
        try {
            loginLog.setIp(clientIpResolver.resolveCurrentRequest());
        } catch (Exception ignored) {
        }
        try {
            ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            HttpServletRequest req = attributes != null ? attributes.getRequest() : null;
            if (req != null) {
                String ua = req.getHeader("User-Agent");
                if (StringUtils.hasText(ua)) {
                    loginLog.setUserAgent(ua.length() > 1024 ? ua.substring(0, 1024) : ua);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void writeSessionEvent(Object loginId, LoginEventType eventType) {
        try {
            LoginLogEntity entity = new LoginLogEntity();
            fillIdentity(entity, loginId);
            entity.setEventType(eventType.name());
            entity.setSuccess(true);
            fillRequestMeta(entity);
            logWriteService.writeLogin(entity);
        } catch (Exception exception) {
            log.error("记录认证事件失败: {}", eventType, exception);
        }
    }

    private void fillIdentity(LoginLogEntity entity, Object loginId) {
        if (loginId == null) {
            return;
        }
        long userId = Long.parseLong(String.valueOf(loginId));
        entity.setUserId(userId);
        UserCacheSnapshot user = userCacheAccessor.requireUser(userId);
        entity.setUsername(user.getUsername());
        entity.setNickname(user.getName());
    }

}
