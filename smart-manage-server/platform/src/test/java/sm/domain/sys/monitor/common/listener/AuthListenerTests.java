package sm.domain.sys.monitor.common.listener;

import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.login.constant.LoginAuditConstant;
import sm.domain.sys.base.user.model.UserCacheSnapshot;
import sm.domain.sys.base.user.service.UserCacheAccessor;
import sm.domain.sys.monitor.common.service.LogWriteService;
import sm.domain.sys.monitor.loginlog.constant.LoginEventType;
import sm.domain.sys.monitor.loginlog.model.entity.LoginLogEntity;
import sm.system.web.ClientIpResolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthListenerTests {
    private final LogWriteService logWriteService = mock(LogWriteService.class);
    private final UserCacheAccessor userCacheAccessor = mock(UserCacheAccessor.class);
    private final AuthListener listener = new AuthListener(logWriteService, userCacheAccessor, mock(ClientIpResolver.class));

    @Test
    void loginSuccessKeepsSubmittedEmailAndAuthenticatedUser() {
        UserCacheSnapshot user = user();
        when(userCacheAccessor.requireUser(9L)).thenReturn(user);
        SaLoginParameter parameter = new SaLoginParameter()
                .setTerminalExtra(LoginAuditConstant.LOGIN_IDENTIFIER, "Member@Example.com");

        listener.doLogin("login", 9L, "unused-token", parameter);

        ArgumentCaptor<LoginLogEntity> captor = ArgumentCaptor.forClass(LoginLogEntity.class);
        verify(logWriteService).writeLogin(captor.capture());
        LoginLogEntity entity = captor.getValue();
        assertEquals("Member@Example.com", entity.getUsername());
        assertEquals(9L, entity.getUserId());
        assertEquals("用户", entity.getNickname());
        assertEquals(LoginEventType.LOGIN_SUCCESS.name(), entity.getEventType());
        assertEquals(true, entity.getSuccess());
    }

    @Test
    void loginWithoutSubmittedIdentifierKeepsSystemUsername() {
        when(userCacheAccessor.requireUser(9L)).thenReturn(user());

        listener.doLogin("login", 9L, "unused-token", new SaLoginParameter());

        ArgumentCaptor<LoginLogEntity> captor = ArgumentCaptor.forClass(LoginLogEntity.class);
        verify(logWriteService).writeLogin(captor.capture());
        assertEquals("member", captor.getValue().getUsername());
    }

    private UserCacheSnapshot user() {
        UserCacheSnapshot user = new UserCacheSnapshot();
        user.setId(9L);
        user.setUsername("member");
        user.setName("用户");
        return user;
    }
}
