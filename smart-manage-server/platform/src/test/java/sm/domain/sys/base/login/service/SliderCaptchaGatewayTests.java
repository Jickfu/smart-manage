package sm.domain.sys.base.login.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.login.model.form.CaptchaTrackForm;
import sm.domain.sys.base.login.model.form.CaptchaTrackPointForm;
import sm.domain.sys.base.login.model.vo.CaptchaChallengeVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SliderCaptchaGatewayTests {
    private final SliderCaptchaStore store = mock(SliderCaptchaStore.class);
    private final SliderCaptchaGenerator generator = mock(SliderCaptchaGenerator.class);
    private final SliderCaptchaGateway gateway = new SliderCaptchaGateway(generator, store);

    @Test
    void onlyRandomIdAndDisplayDataReachTheClient() throws Exception {
        var challenge = new CaptchaChallengeVO();
        challenge.setBackgroundImage("background");
        challenge.setTemplateImage("piece");
        when(generator.generate()).thenReturn(new SliderCaptchaGenerator.Generated(challenge, 240));
        when(store.save("User", 240, 60)).thenReturn("opaque-id");

        var result = gateway.createChallenge("User", new LoginProtectionService.PreparedChallenge(5000, () -> 60));
        assertEquals("opaque-id", result.getChallengeId());
        assertEquals(5000, result.getMinIntervalMillis());
        String json = JsonMapper.builder().build().writeValueAsString(result);
        assertFalse(json.contains("240"));
        assertFalse(json.contains("accountDigest"));
        assertFalse(json.contains("targetLeft"));
    }

    @Test
    void challengeExpirationIsCheckedAfterGenerationBeforeSaving() {
        var challenge = new CaptchaChallengeVO();
        when(generator.generate()).thenReturn(new SliderCaptchaGenerator.Generated(challenge, 240));
        var prepared = new LoginProtectionService.PreparedChallenge(5000, () -> {
            throw new BizException(ResultEnum.CONFIG_ERROR, "挑战有效期无效");
        });

        var exception = assertThrows(BizException.class, () -> gateway.createChallenge("User", prepared));
        assertEquals(ResultEnum.CONFIG_ERROR.getCode(), exception.getCode());
        verify(generator).generate();
        verifyNoInteractions(store);
    }

    @Test
    void matchingUsesTheSameNormalizedIdentityAsTheTicket() {
        var answer = new SliderCaptchaStore.Answer(240, LoginProtectionService.captchaIdentityDigest(" User "));
        when(store.consume("valid")).thenReturn(answer);
        when(store.consume("other")).thenReturn(answer);
        when(store.consume("email")).thenReturn(new SliderCaptchaStore.Answer(240,
                LoginProtectionService.captchaIdentityDigest(" User@Example.org ")));
        assertTrue(gateway.verify("User", "valid", track()));
        assertFalse(gateway.verify("user", "other", track()));
        assertTrue(gateway.verify("user@example.org", "email", track()));
        verify(store).consume("other");
    }

    @Test
    void acceptsScaledImagesAndBacktrackingButLimitsToleranceInOriginalPixels() {
        var track = track();
        assertTrue(SliderCaptchaValidator.matches(track, 240));
        assertTrue(SliderCaptchaValidator.matches(track, 248));
        assertFalse(SliderCaptchaValidator.matches(track, 249));
        track.setBackgroundImageWidth(600);
        track.setBackgroundImageHeight(360);
        track.setTemplateImageHeight(360);
        track.setTemplateImageWidth(110);
        assertTrue(SliderCaptchaValidator.matches(track, 120));
        assertFalse(SliderCaptchaValidator.matches(track, 129));
        track.setTemplateImageWidth(55);
        assertFalse(SliderCaptchaValidator.matches(track, 120));
    }

    @Test
    void acceptsASingleClockTickButRejectsSamplesOutsideTheDrag() {
        var track = track();
        track.setStopTime(track.getStartTime());
        track.getTrackList().forEach(point -> point.setT(0f));
        assertTrue(SliderCaptchaValidator.matches(track, 240));
        assertFalse(SliderCaptchaValidator.matches(track, 300));
        track.getTrackList().getLast().setT(1f);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
        track.getTrackList().getLast().setT(0f);
        track.setStopTime(track.getStartTime() - 1);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
    }

    @ParameterizedTest
    @CsvSource({"690,414,127,276", "1230,738,226,492"})
    void roundsHalfPixelPieceWidthsLikeTheCanvas(int width, int height, int pieceWidth, int left) {
        var track = track();
        track.setBackgroundImageWidth(width);
        track.setBackgroundImageHeight(height);
        track.setTemplateImageHeight(height);
        track.setTemplateImageWidth(pieceWidth);
        track.setLeft(left);
        track.getTrackList().getLast().setX((float) left);
        assertTrue(SliderCaptchaValidator.matches(track, 240));
        track.setTemplateImageWidth(pieceWidth - 1);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
    }

    @Test
    void rejectsInconsistentPositionEventsAndTiming() {
        var track = track();
        track.setTop(1);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
        track.setTop(0);
        track.getTrackList().getLast().setX(108f);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
        track.getTrackList().getLast().setX(120f);
        track.getTrackList().get(1).setType("up");
        assertFalse(SliderCaptchaValidator.matches(track, 240));
        track.getTrackList().get(1).setType("move");
        track.getTrackList().get(1).setT(320f);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
        track.getTrackList().get(1).setT(150f);
        track.setStopTime(1050L);
        assertFalse(SliderCaptchaValidator.matches(track, 240));
    }

    @Test
    void requestValidationRequiresCompleteBoundedSamples() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var track = track();
            assertTrue(validator.validate(track).isEmpty());
            track.setTrackList(null);
            assertFalse(validator.validate(track).isEmpty());
            var points = new ArrayList<>(track().getTrackList());
            track.setTrackList(points);
            points.add(null);
            assertFalse(validator.validate(track).isEmpty());
            points.removeLast();
            points.addAll(1, Collections.nCopies(509, point("move", 120, 150)));
            assertTrue(validator.validate(track).isEmpty());
            points.add(1, point("move", 120, 150));
            assertFalse(validator.validate(track).isEmpty());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailureBlocksCreationAndVerification() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        var accessor = mock(LoginRedisAccessor.class);
        var realStore = new SliderCaptchaStore(redis, accessor, new LoginCacheJsonCodec(JsonMapper.builder().build()));
        when(redis.opsForValue()).thenReturn(values);
        var unavailable = new RedisConnectionFailureException("offline");
        doThrow(unavailable).when(values).set(anyString(), anyString(), eq(67L), eq(TimeUnit.SECONDS));
        when(accessor.getAndDelete(anyString())).thenReturn(null).thenThrow(unavailable);
        assertThrows(RedisConnectionFailureException.class, () -> realStore.save("user", 240, 67));
        var expired = assertThrows(BizException.class, () -> realStore.consume("expired"));
        assertEquals(ResultEnum.CAPTCHA_EXPIRE.getCode(), expired.getCode());
        assertThrows(RedisConnectionFailureException.class, () -> realStore.consume("unavailable"));
    }

    static CaptchaTrackForm track() {
        var track = new CaptchaTrackForm();
        track.setBackgroundImageWidth(300);
        track.setBackgroundImageHeight(180);
        track.setTemplateImageWidth(55);
        track.setTemplateImageHeight(180);
        track.setTop(0);
        track.setLeft(120);
        track.setStartTime(1000L);
        track.setStopTime(1300L);
        track.setTrackList(List.of(point("down", 0, 0), point("move", 125, 200), point("up", 120.25f, 300)));
        return track;
    }

    private static CaptchaTrackPointForm point(String type, float offset, float elapsed) {
        var point = new CaptchaTrackPointForm();
        point.setType(type);
        point.setX(offset);
        point.setY(0f);
        point.setT(elapsed);
        return point;
    }
}
