package sm.domain.sys.base.login.service;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.login.constant.LoginProtectionParam;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 仅连接隔离的本机 Redis，挑战和限流计数均使用本次测试的随机键。 */
@EnabledIfSystemProperty(named = "smartManage.testRedisPort", matches = "[0-9]+")
class SliderCaptchaRedisTests {
    @Test
    void counterStartsAFixedWindowAndRepairsMissingExpiration() {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("smartManage.testRedisPort"));
        try {
            factory.afterPropertiesSet();
            var template = new StringRedisTemplate(factory);
            var accessor = new LoginRedisAccessor(template);
            String key = "test:captcha-minute:" + UUID.randomUUID();
            try {
                assertEquals(1L, accessor.incrementWithWindow(key, 60L));
                long initialTtl = template.getExpire(key, TimeUnit.MILLISECONDS);
                assertTrue(initialTtl > 0 && initialTtl <= 60_000);

                // 后续请求即使使用更长的窗口参数，也不能推迟本窗口的结束时间。
                assertEquals(2L, accessor.incrementWithWindow(key, 120L));
                long remainingTtl = template.getExpire(key, TimeUnit.MILLISECONDS);
                assertTrue(remainingTtl > 0 && remainingTtl <= initialTtl);

                // 模拟旧实现首次递增后未设置有效期，修复时保留已有计数。
                template.opsForValue().set(key, "7");
                assertEquals(-1L, template.getExpire(key));
                assertEquals(8L, accessor.incrementWithWindow(key, 60L));
                long repairedTtl = template.getExpire(key, TimeUnit.MILLISECONDS);
                assertTrue(repairedTtl > 0 && repairedTtl <= 60_000);
            } finally {
                template.delete(key);
            }
        } finally {
            factory.destroy();
        }
    }

    @Test
    void onlyOneInstanceCanUseAChallengeAndAnIncorrectAttemptConsumesIt() throws Exception {
        int port = Integer.getInteger("smartManage.testRedisPort");
        var firstFactory = new LettuceConnectionFactory("127.0.0.1", port);
        var secondFactory = new LettuceConnectionFactory("127.0.0.1", port);
        try (var executor = Executors.newFixedThreadPool(2)) {
            firstFactory.afterPropertiesSet();
            secondFactory.afterPropertiesSet();
            var firstStore = store(firstFactory);
            var secondStore = store(secondFactory);
            var generator = mock(SliderCaptchaGenerator.class);
            var first = new SliderCaptchaGateway(generator, firstStore);
            var second = new SliderCaptchaGateway(generator, secondStore);

            String failedId = firstStore.save("user", 300);
            assertFalse(second.verify("user", failedId, SliderCaptchaGatewayTests.track()));
            var expired = assertThrows(BizException.class, () -> firstStore.consume(failedId));
            assertEquals(ResultEnum.CAPTCHA_EXPIRE.getCode(), expired.getCode());

            String challengeId = firstStore.save("user", 240);
            var barrier = new CyclicBarrier(2);
            var firstAttempt = executor.submit(() -> verifyOnce(first, challengeId, barrier));
            var secondAttempt = executor.submit(() -> verifyOnce(second, challengeId, barrier));
            assertNotEquals(firstAttempt.get(10, TimeUnit.SECONDS), secondAttempt.get(10, TimeUnit.SECONDS));
        } finally {
            firstFactory.destroy();
            secondFactory.destroy();
        }
    }

    private static boolean verifyOnce(SliderCaptchaGateway gateway, String challengeId, CyclicBarrier barrier) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        try {
            boolean accepted = gateway.verify("user", challengeId, SliderCaptchaGatewayTests.track());
            assertTrue(accepted);
            return true;
        } catch (BizException exception) {
            assertEquals(ResultEnum.CAPTCHA_EXPIRE.getCode(), exception.getCode());
            return false;
        }
    }

    private static SliderCaptchaStore store(LettuceConnectionFactory factory) {
        var template = new StringRedisTemplate(factory);
        var parameters = mock(SysParamService.class);
        when(parameters.getInt(LoginProtectionParam.CAPTCHA_CHALLENGE_EXPIRE_SECONDS)).thenReturn(60);
        return new SliderCaptchaStore(template, parameters, new LoginRedisAccessor(template), new LoginCacheJsonCodec(JsonMapper.builder().build()));
    }
}
