package sm.domain.sys.base.login.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import sm.domain.sys.base.login.constant.LoginProtectionParam;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class LoginProtectionServiceTests {
    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final SysParamService sysParamService = mock(SysParamService.class);
    private final LoginRedisAccessor loginRedisAccessor = mock(LoginRedisAccessor.class);
    private LoginProtectionService service;

    @BeforeEach
    void setUp() {
        service = new LoginProtectionService(redisTemplate, sysParamService, loginRedisAccessor);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
    }

    @Test
    void captchaCreationAppliesIntervalAndMinuteLimit() throws Exception {
        when(sysParamService.integerSnapshot()).thenReturn(Map.of(
                LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS, 1000,
                LoginProtectionParam.CAPTCHA_IP_MAX_PER_MINUTE, 10,
                LoginProtectionParam.CAPTCHA_CHALLENGE_EXPIRE_SECONDS, 67)::get);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(1000L), eq(TimeUnit.MILLISECONDS)))
                .thenReturn(true);
        String key = "sys:base:login-protection:captcha-minute:" + digest("127.0.0.1");
        when(loginRedisAccessor.incrementWithWindow(key, 60L)).thenReturn(10L, 11L);

        var prepared = service.prepareChallenge("Administrator", "127.0.0.1");
        assertEquals(1000, prepared.intervalMillis());
        assertEquals(67, prepared.expireSeconds().getAsInt());
        verify(sysParamService).integerSnapshot();
        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("Administrator", "127.0.0.1"));
        assertEquals(ResultEnum.REQUEST_LIMIT.getCode(), exception.getCode());
        verify(sysParamService, times(2)).integerSnapshot();
        verifyNoMoreInteractions(sysParamService);
    }

    @Test
    void captchaCreationRejectsMissingMinuteCount() {
        when(sysParamService.integerSnapshot()).thenReturn(Map.of(
                LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS, 1000,
                LoginProtectionParam.CAPTCHA_IP_MAX_PER_MINUTE, 10)::get);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(1000L), eq(TimeUnit.MILLISECONDS)))
                .thenReturn(true);
        when(loginRedisAccessor.incrementWithWindow(anyString(), eq(60L))).thenReturn(null);

        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("administrator", "127.0.0.1"));
        assertEquals(ResultEnum.SERVER_ERROR.getCode(), exception.getCode());
    }

    @Test
    void captchaCreationRejectsRequestsInsideMinimumInterval() {
        when(sysParamService.integerSnapshot()).thenReturn(Map.of(LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS, 1000)::get);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(1000L), eq(TimeUnit.MILLISECONDS)))
                .thenReturn(false);

        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("administrator", "127.0.0.1"));

        assertEquals(ResultEnum.REQUEST_LIMIT.getCode(), exception.getCode());
        verifyNoInteractions(loginRedisAccessor);
    }

    @Test
    void authenticationFailureUsesOneSnapshotAndReadsNewLimitsOnTheNextAttempt() throws Exception {
        // 第一次未触发封禁，缺少时长参数也应正常计数。下一次三类阈值和窗口都已更新。
        var first = Map.of(LoginProtectionParam.FAILURE_WINDOW_MINUTES, 5,
                LoginProtectionParam.ACCOUNT_MAX_FAILURES, 2, LoginProtectionParam.IP_MAX_FAILURES, 3,
                LoginProtectionParam.ACCOUNT_IP_MAX_FAILURES, 4);
        var next = Map.of(LoginProtectionParam.FAILURE_WINDOW_MINUTES, 10,
                LoginProtectionParam.ACCOUNT_MAX_FAILURES, 1, LoginProtectionParam.ACCOUNT_BLOCK_SECONDS, 30,
                LoginProtectionParam.IP_MAX_FAILURES, 1, LoginProtectionParam.IP_BLOCK_MINUTES, 2,
                LoginProtectionParam.ACCOUNT_IP_MAX_FAILURES, 1, LoginProtectionParam.ACCOUNT_IP_BLOCK_MINUTES, 3);
        when(sysParamService.integerSnapshot()).thenReturn(first::get).thenReturn(next::get);
        when(loginRedisAccessor.incrementWithWindow(anyString(), eq(300L))).thenReturn(1L);
        when(loginRedisAccessor.incrementWithWindow(anyString(), eq(600L))).thenReturn(1L);

        service.recordAuthenticationFailure("user:1", "127.0.0.1");
        verify(sysParamService).integerSnapshot();
        verify(loginRedisAccessor, times(3)).incrementWithWindow(anyString(), eq(300L));
        verifyNoInteractions(valueOperations);

        service.recordAuthenticationFailure("user:1", "127.0.0.1");
        verify(sysParamService, times(2)).integerSnapshot();
        verifyNoMoreInteractions(sysParamService);
        verify(loginRedisAccessor, times(3)).incrementWithWindow(anyString(), eq(600L));
        String prefix = "sys:base:login-protection:";
        String account = digest("user:1");
        String address = digest("127.0.0.1");
        verify(valueOperations).set(prefix + "account-block:" + account, "1", 30L, TimeUnit.SECONDS);
        verify(valueOperations).set(prefix + "ip-block:" + address, "1", 2L, TimeUnit.MINUTES);
        verify(valueOperations).set(prefix + "pair-block:" + account + ":" + address, "1", 3L, TimeUnit.MINUTES);
    }

    @Test
    void invalidBlockDurationFailsOnlyWhenThresholdIsReached() {
        when(sysParamService.integerSnapshot()).thenReturn(Map.of(
                LoginProtectionParam.FAILURE_WINDOW_MINUTES, 5,
                LoginProtectionParam.ACCOUNT_MAX_FAILURES, 2,
                LoginProtectionParam.ACCOUNT_BLOCK_SECONDS, 0)::get);
        when(loginRedisAccessor.incrementWithWindow(anyString(), eq(300L))).thenReturn(2L);

        var failure = assertThrows(BizException.class,
                () -> service.recordAuthenticationFailure("user:1", "127.0.0.1"));
        assertEquals(ResultEnum.CONFIG_ERROR.getCode(), failure.getCode());
        verify(loginRedisAccessor).incrementWithWindow(anyString(), eq(300L));
        verifyNoInteractions(valueOperations);
    }

    @Test
    void captchaTicketPreservesUsernameCaseAndIsConsumedAtomically() throws Exception {
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_TICKET_EXPIRE_SECONDS)).thenReturn(90);
        String ticket = service.issueCaptchaTicket(" Alex ");
        String key = "sys:base:login-protection:captcha-ticket:v2:" + ticket;
        verify(valueOperations).set(key, digest("Alex"), 90L, TimeUnit.SECONDS);
        when(loginRedisAccessor.getAndDelete(key)).thenReturn(digest("Alex"));

        BizException exception = assertThrows(BizException.class,
                () -> service.consumeCaptchaTicket("alex", "127.0.0.1", ticket));

        assertEquals(ResultEnum.CAPTCHA_ERROR.getCode(), exception.getCode());
        verify(loginRedisAccessor).getAndDelete(key);
    }

    @Test
    void captchaTicketAcceptsNormalizedEmail() throws Exception {
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_TICKET_EXPIRE_SECONDS)).thenReturn(90);
        String ticket = service.issueCaptchaTicket(" Alex@Example.org ");
        String key = "sys:base:login-protection:captcha-ticket:v2:" + ticket;
        verify(valueOperations).set(key, digest("alex@example.org"), 90L, TimeUnit.SECONDS);
        when(loginRedisAccessor.getAndDelete(key)).thenReturn(digest("alex@example.org"));

        service.consumeCaptchaTicket("alex@EXAMPLE.ORG", "127.0.0.1", ticket);
        verify(loginRedisAccessor).getAndDelete(key);
    }

    @Test
    void expiredCaptchaTicketCannotReachPasswordAuthentication() {
        when(loginRedisAccessor.getAndDelete(anyString())).thenReturn(null);

        BizException exception = assertThrows(BizException.class,
                () -> service.consumeCaptchaTicket("administrator", "127.0.0.1", "expired"));

        assertEquals(ResultEnum.CAPTCHA_EXPIRE.getCode(), exception.getCode());
    }

    @Test
    void blockedAccountIpPairIsRejectedBeforeCreatingChallenge() {
        when(redisTemplate.hasKey(anyString())).thenReturn(true);

        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("administrator", "127.0.0.1"));

        assertEquals(ResultEnum.REQUEST_LIMIT.getCode(), exception.getCode());
        verifyNoInteractions(sysParamService);
    }

    private String digest(String value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
