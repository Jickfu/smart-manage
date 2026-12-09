package sm.domain.sys.base.login.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.login.constant.LoginAuditConstant;
import sm.domain.sys.base.user.model.vo.UserAuthentication;
import sm.system.security.CsrfTokenManager;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class UserSessionServiceTests {
    @Test
    void loginStoresAuthenticationSnapshotWithoutUpgradingIt() {
        var currentUserContext = mock(CurrentUserContext.class);
        var service = new UserSessionService(currentUserContext, mock(CsrfTokenManager.class));
        var authentication = new UserAuthentication(1L, "user", "用户", false, false, 10L, 7L, null);
        var session = mock(SaSession.class);
        try (var sessions = mockStatic(StpUtil.class)) {
            sessions.when(StpUtil::getTokenSession).thenReturn(session);
            service.completeLogin(authentication, "Member@Example.com");
            verify(session).set(SessionCredentialGuard.GENERATION_CLAIM, "7");
            var parameter = ArgumentCaptor.forClass(SaLoginParameter.class);
            sessions.verify(() -> StpUtil.login(eq(1L), parameter.capture()));
            assertEquals("Member@Example.com", parameter.getValue().getTerminalExtra(LoginAuditConstant.LOGIN_IDENTIFIER));
            verify(currentUserContext).initializeIdentity(10L, "user", false);
            assertThrows(IllegalStateException.class, () -> service.completeLogin(
                    new UserAuthentication(2L, "user2", "用户2", false, false, 10L, null, null), "user2"));
            sessions.verify(() -> StpUtil.login(eq(2L), any(SaLoginParameter.class)), never());
        }
    }
}
