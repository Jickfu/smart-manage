package sm.domain.sys.base.login.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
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
import static org.mockito.Mockito.verify;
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
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS)).thenReturn(1000);
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_IP_MAX_PER_MINUTE)).thenReturn(10);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(1000L), eq(TimeUnit.MILLISECONDS)))
                .thenReturn(true);
        String key = "sys:base:login-protection:captcha-minute:" + digest("127.0.0.1");
        when(loginRedisAccessor.incrementWithWindow(key, 60L)).thenReturn(10L, 11L);

        assertEquals(1000, service.prepareChallenge("Administrator", "127.0.0.1"));
        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("Administrator", "127.0.0.1"));
        assertEquals(ResultEnum.REQUEST_LIMIT.getCode(), exception.getCode());
    }

    @Test
    void captchaCreationRejectsMissingMinuteCount() {
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS)).thenReturn(1000);
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_IP_MAX_PER_MINUTE)).thenReturn(10);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(1000L), eq(TimeUnit.MILLISECONDS)))
                .thenReturn(true);
        when(loginRedisAccessor.incrementWithWindow(anyString(), eq(60L))).thenReturn(null);

        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("administrator", "127.0.0.1"));
        assertEquals(ResultEnum.SERVER_ERROR.getCode(), exception.getCode());
    }

    @Test
    void captchaCreationRejectsRequestsInsideMinimumInterval() {
        when(sysParamService.getInt(LoginProtectionParam.CAPTCHA_MIN_INTERVAL_MILLIS)).thenReturn(1000);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), eq(1000L), eq(TimeUnit.MILLISECONDS)))
                .thenReturn(false);

        BizException exception = assertThrows(BizException.class,
                () -> service.prepareChallenge("administrator", "127.0.0.1"));

        assertEquals(ResultEnum.REQUEST_LIMIT.getCode(), exception.getCode());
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
    }

    private String digest(String value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
