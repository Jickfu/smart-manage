package sm.domain.sys.base.login.service;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.login.constant.LoginProtectionParam;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 多实例共享挑战，一次性票据由登录保护服务单独管理。 */
@Component
@RequiredArgsConstructor
class SliderCaptchaStore {
    // 与旧引擎的临时数据分开，升级时旧挑战按原 TTL 自然过期。
    private static final String KEY_PREFIX = "sys:base:captcha-challenge:v2:";

    private final StringRedisTemplate redisTemplate;
    private final SysParamService sysParamService;
    private final LoginRedisAccessor loginRedisAccessor;
    private final LoginCacheJsonCodec cacheJsonCodec;

    String save(String username, int targetLeft) {
        String number = LoginProtectionParam.CAPTCHA_CHALLENGE_EXPIRE_SECONDS;
        int expireSeconds = LoginProtectionParam.requirePositive(number, sysParamService.getInt(number), ResultEnum.CONFIG_ERROR);
        String challengeId = UUID.randomUUID().toString();
        var answer = new Answer(targetLeft, LoginProtectionService.captchaIdentityDigest(username));
        redisTemplate.opsForValue().set(KEY_PREFIX + challengeId, cacheJsonCodec.write(answer), expireSeconds, TimeUnit.SECONDS);
        return challengeId;
    }

    Answer consume(String challengeId) {
        String json = loginRedisAccessor.getAndDelete(KEY_PREFIX + challengeId);
        if (json == null) {
            throw new BizException(ResultEnum.CAPTCHA_EXPIRE, "滑块验证已失效，请重新验证");
        }
        Answer answer = cacheJsonCodec.read(json, Answer.class);
        if (answer == null || answer.targetLeft() <= 0 || answer.targetLeft() > SliderCaptchaGenerator.WIDTH - SliderCaptchaGenerator.PIECE_WIDTH || answer.accountDigest() == null) {
            throw new BizException(ResultEnum.SERVER_ERROR, "认证服务暂不可用");
        }
        return answer;
    }

    record Answer(int targetLeft, String accountDigest) {
    }
}
