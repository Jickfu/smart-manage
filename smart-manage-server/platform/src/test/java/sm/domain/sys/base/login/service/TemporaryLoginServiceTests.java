package sm.domain.sys.base.login.service;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import sm.domain.sys.base.common.helper.TemporaryLoginCredential;
import sm.domain.sys.base.login.model.TemporaryLoginGrant;
import sm.domain.sys.base.user.model.vo.UserAuthentication;
import sm.domain.sys.base.user.service.UserAuthenticationService;
import sm.domain.sys.base.user.service.UserCacheAccessor;
import sm.domain.sys.monitor.common.service.LogWriteService;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;
import sm.system.security.crypto.BrowserPasswordCipher;
import sm.system.web.ClientIpResolver;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemporaryLoginServiceTests {
    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final UserAuthenticationService userAuthenticationService = mock(UserAuthenticationService.class);
    private final UserCacheAccessor userCacheAccessor = mock(UserCacheAccessor.class);
    private final UserSessionService userSessionService = mock(UserSessionService.class);
    private final LoginRedisAccessor loginRedisAccessor = mock(LoginRedisAccessor.class);
    private final LoginCacheJsonCodec cacheJsonCodec = mock(LoginCacheJsonCodec.class);
    private final TemporaryLoginService service = new TemporaryLoginService(
            redisTemplate,
            mock(CurrentUserContext.class),
            userAuthenticationService,
            userCacheAccessor,
            userSessionService,
            mock(LogWriteService.class),
            mock(ClientIpResolver.class),
            loginRedisAccessor,
            cacheJsonCodec,
            mock(BrowserPasswordCipher.class));

    @Test
    void recognizesOnlyVersionedTemporaryCredential() {
        assertTrue(TemporaryLoginCredential.matches(TemporaryLoginCredential.create()));
        assertFalse(TemporaryLoginCredential.matches("ordinary-password"));
        assertFalse(TemporaryLoginCredential.matches("SMTL1.ordinary-password"));
        assertFalse(TemporaryLoginCredential.matches("SMTL1." + "a".repeat(42) + "!"));
        assertFalse(TemporaryLoginCredential.matches("SMTL1." + "a".repeat(42) + "B"));
    }

    @Test
    void trimmedUsernameStillRequiresTheOriginalCredentialGeneration() {
        TemporaryLoginGrant grant = new TemporaryLoginGrant("grant", 1L, 9L, "target", 3L,
                "排障", LocalDateTime.now().plusMinutes(5));
        when(loginRedisAccessor.getAndDelete(startsWith("sys:base:temporary-login:"))).thenReturn("grant-json");
        when(cacheJsonCodec.read("grant-json", TemporaryLoginGrant.class)).thenReturn(grant);
        var authentication = new UserAuthentication(9L, "target", "目标用户", false, false, 10L, 4L, null);
        when(userAuthenticationService.authenticateTemporaryLogin(9L, "target")).thenReturn(authentication);

        assertThrows(BizException.class, () -> service.consume(" target ", TemporaryLoginCredential.create()));
        verify(userAuthenticationService).authenticateTemporaryLogin(9L, "target");
        verify(userSessionService, never()).completeTemporaryLogin(authentication, 1L, "grant", "排障");
    }

    @Test
    void usernameMismatchStillConsumesGrantAndCannotCreateSession() {
        TemporaryLoginGrant grant = new TemporaryLoginGrant("grant", 1L, 9L, "target", 3L,
                "排障", LocalDateTime.now().plusMinutes(5));
        when(loginRedisAccessor.getAndDelete(startsWith("sys:base:temporary-login:"))).thenReturn("grant-json");
        when(cacheJsonCodec.read("grant-json", TemporaryLoginGrant.class)).thenReturn(grant);

        assertThrows(BizException.class, () -> service.consume("other-user", TemporaryLoginCredential.create()));

        verify(loginRedisAccessor).getAndDelete(startsWith("sys:base:temporary-login:"));
        verify(userAuthenticationService, never()).authenticateTemporaryLogin(9L, "target");
    }
}
