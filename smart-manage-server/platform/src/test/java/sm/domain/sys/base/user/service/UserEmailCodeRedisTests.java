package sm.domain.sys.base.user.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.message.email.contract.EmailNotificationSender;
import sm.domain.sys.message.email.contract.SensitiveEmailNotificationCommand;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 仅在隔离 Redis 使用随机测试邮箱，验证签发、消费和投递前检查共享同一份状态。 */
@EnabledIfSystemProperty(named = "smartManage.testRedisPort", matches = "[0-9]+")
class UserEmailCodeRedisTests {
    @Test
    void replacementConsumptionAndLateFailureInvalidateOnlyTheExpectedIssuance() {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("smartManage.testRedisPort"));
        try {
            factory.afterPropertiesSet();
            var redis = new StringRedisTemplate(factory);
            var sender = mock(EmailNotificationSender.class);
            var settings = mock(SysParamService.class);
            when(settings.getInt(anyString())).thenReturn(5);
            var codes = new UserEmailPasswordService(null, null, sender, redis, settings, null, null, null, null);
            var state = new UserEmailCodeStateService(null, redis);
            String email = UUID.randomUUID() + "@example.com";
            List<String> keys = UserEmailPasswordService.codeKeys("registration:" + UserEmailPasswordService.digest(email));
            var latest = new AtomicReference<SensitiveEmailNotificationCommand>();
            try {
                when(sender.enqueueSensitive(any())).thenAnswer(call -> {
                    latest.set(call.getArgument(0));
                    return 1L;
                });
                codes.issueRegistrationCode(email);
                var first = latest.get();
                assertTrue(first.validUntil().isAfter(LocalDateTime.now()));
                assertTrue(state.isCurrent(first.issuanceScope(), email, first.idempotencyKey()));
                assertThrows(BizException.class, () -> codes.issueRegistrationCode(email));
                redis.delete(keys.getLast());
                codes.issueRegistrationCode(email);
                var replacement = latest.get();
                assertNotEquals(first.idempotencyKey(), replacement.idempotencyKey());
                assertFalse(state.isCurrent(first.issuanceScope(), email, first.idempotencyKey()));
                var matcher = Pattern.compile("[0-9]{6}").matcher(replacement.textBody());
                assertTrue(matcher.find());
                assertTrue(codes.consumeRegistrationCode(email, matcher.group()));
                assertFalse(codes.consumeRegistrationCode(email, matcher.group()));
                assertFalse(state.isCurrent(replacement.issuanceScope(), email, replacement.idempotencyKey()));

                // 模拟首个入队调用延迟失败，其间限流窗口已结束并成功发出新码。
                redis.delete(keys.getLast());
                when(sender.enqueueSensitive(any())).thenAnswer(call -> {
                    redis.delete(keys.getLast());
                    codes.issueRegistrationCode(email);
                    throw new IllegalStateException("模拟早期入队失败");
                }).thenAnswer(call -> {
                    latest.set(call.getArgument(0));
                    return 2L;
                });
                assertThrows(IllegalStateException.class, () -> codes.issueRegistrationCode(email));
                var active = latest.get();
                assertTrue(state.isCurrent(active.issuanceScope(), email, active.idempotencyKey()));
                assertThrows(BizException.class, () -> codes.issueRegistrationCode(email));
                for (int index = 0; index < 5; index++) {
                    assertFalse(codes.consumeRegistrationCode(email, "invalid"));
                }
                assertFalse(state.isCurrent(active.issuanceScope(), email, active.idempotencyKey()));
            } finally {
                redis.delete(keys);
            }
        } finally {
            factory.destroy();
        }
    }

    @Test
    void changedCredentialGenerationAndOtherPurposesCannotReceiveOldCodes() {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("smartManage.testRedisPort"));
        try {
            factory.afterPropertiesSet();
            var redis = new StringRedisTemplate(factory);
            var sender = mock(EmailNotificationSender.class);
            var settings = mock(SysParamService.class);
            when(settings.getInt(anyString())).thenReturn(5);
            var users = mock(UserMapper.class);
            var actor = mock(CurrentUserContext.class);
            UserEntity user = new UserEntity();
            user.setId(1L);
            user.setEmail(UUID.randomUUID() + "@example.com");
            user.setEmailVerifiedAt(LocalDateTime.now());
            user.setEnabled(true);
            user.setCredentialGeneration(1L);
            when(actor.getUserId()).thenReturn(1L);
            when(users.selectById(1L)).thenReturn(user);
            var codes = new UserEmailPasswordService(users, null, sender, redis, settings, actor, null, null, null);
            var state = new UserEmailCodeStateService(users, redis);
            String namespace = UserEmailPasswordService.namespace("current", UserEmailPasswordService.snapshot(user));
            var latest = new AtomicReference<SensitiveEmailNotificationCommand>();
            try {
                when(sender.enqueueSensitive(any())).thenAnswer(call -> {
                    latest.set(call.getArgument(0));
                    return 1L;
                });
                codes.requestCurrentCode();
                var active = latest.get();
                assertTrue(state.isCurrent(active.issuanceScope(), user.getEmail(), active.idempotencyKey()));
                assertFalse(state.isCurrent("recovery:1", user.getEmail(), active.idempotencyKey()));
                user.setCredentialGeneration(2L);
                assertFalse(state.isCurrent(active.issuanceScope(), user.getEmail(), active.idempotencyKey()));
            } finally {
                redis.delete(UserEmailPasswordService.codeKeys(namespace));
            }
        } finally {
            factory.destroy();
        }
    }
}
