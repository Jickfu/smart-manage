package sm.domain.sys.base.login.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.login.model.form.CaptchaTrackForm;
import sm.domain.sys.base.login.model.vo.CaptchaChallengeVO;

/** 拼图挑战只对外暴露图片和随机标识，答案始终留在服务端。 */
@Component
@RequiredArgsConstructor
class SliderCaptchaGateway {
    private final SliderCaptchaGenerator generator;
    private final SliderCaptchaStore store;

    CaptchaChallengeVO createChallenge(String username, LoginProtectionService.PreparedChallenge prepared) {
        var generated = generator.generate();
        var challenge = generated.challenge();
        challenge.setChallengeId(store.save(username, generated.targetLeft(), prepared.expireSeconds().getAsInt()));
        challenge.setMinIntervalMillis(prepared.intervalMillis());
        return challenge;
    }

    boolean verify(String username, String challengeId, CaptchaTrackForm track) {
        // 先原子消费，再检查绑定和轨迹。即使标识不匹配或拼图错误也不能重试同一张图。
        var answer = store.consume(challengeId);
        return LoginProtectionService.captchaIdentityDigest(username).equals(answer.accountDigest())
                && SliderCaptchaValidator.matches(track, answer.targetLeft());
    }
}
