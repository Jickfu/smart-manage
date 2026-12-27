package sm.system.exception;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import sm.system.response.ResultEnum;
import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExceptionResultResolverTests {

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void unknownFailureWithOrWithoutServletContextStillReturnsSafeResult(boolean servletContext) {
        RequestAttributes previousAttributes = RequestContextHolder.getRequestAttributes();
        String previousTraceId = TraceIdUtil.getTraceId();
        Logger logger = (Logger) LoggerFactory.getLogger(ExceptionResultResolver.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        RequestContextHolder.resetRequestAttributes();
        if (servletContext) {
            var request = new org.springframework.mock.web.MockHttpServletRequest("POST", "/synthetic-raw-address");
            RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));
        }
        TraceIdUtil.setTraceId("review-safe-diagnostic");
        try {
            var result = ExceptionResultResolver.resolve(new IllegalStateException("synthetic-raw-request-body",
                    new IllegalArgumentException("synthetic-raw-cause")));

            assertEquals(ResultEnum.SERVER_ERROR.getCode(), result.getCode());
            assertEquals(ResultEnum.SERVER_ERROR.getMsg(), result.getMsg());
            assertEquals(sm.system.response.FeedbackLevel.ERROR, result.getFeedbackLevel());
            assertEquals(1, appender.list.size());
            ILoggingEvent event = appender.list.get(0);
            assertTrue(event.getFormattedMessage().contains(IllegalStateException.class.getName()));
            assertTrue(event.getFormattedMessage().contains("review-safe-diagnostic"));
            assertFalse(event.getFormattedMessage().contains("synthetic-raw-address"));
            assertFalse(event.getFormattedMessage().contains("synthetic-raw-request-body"));
            assertFalse(event.getFormattedMessage().contains("synthetic-raw-cause"));
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
            RequestContextHolder.setRequestAttributes(previousAttributes);
            TraceIdUtil.setTraceId(previousTraceId);
        }
    }

    @Test
    void authenticationFailureBeforeRequestBindingKeepsTheErrorChannelAvailable() {
        var previous = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        try {
            var result = ExceptionResultResolver.resolve(new cn.dev33.satoken.exception.SaTokenException("private credential"));
            assertEquals(ResultEnum.SERVER_ERROR.getCode(), result.getCode());
            assertEquals(ResultEnum.SERVER_ERROR.getMsg(), result.getMsg());
        } finally {
            RequestContextHolder.setRequestAttributes(previous);
        }
    }

    @Test
    void constraintDiagnosticsRetainStateButDoNotExposeDatabaseRowValues() {
        Logger logger = (Logger) LoggerFactory.getLogger(ExceptionResultResolver.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            var result = ExceptionResultResolver.resolve(new org.springframework.dao.DataIntegrityViolationException(
                    "private parameters", new java.sql.SQLException("private row", "23505")));
            assertEquals(ResultEnum.UNIQUE_CONFLICT.getCode(), result.getCode());
            var event = appender.list.getFirst();
            assertTrue(event.getFormattedMessage().contains("23505"));
            assertFalse(event.getFormattedMessage().contains("private"));
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void queryTimeoutHasSafeDistinctFeedbackWithoutImplyingWriteRollback() {
        var result = ExceptionResultResolver.resolve(
                new org.springframework.dao.QueryTimeoutException("private query text"));
        assertEquals(ResultEnum.QUERY_TIMEOUT.getCode(), result.getCode());
        assertEquals(ResultEnum.QUERY_TIMEOUT.getMsg(), result.getMsg());
        assertEquals(sm.system.response.FeedbackLevel.ERROR, result.getFeedbackLevel());
    }

    @Test
    void redisConnectionFailureUsesConfigurationErrorInsteadOfGenericPersistenceError() {
        var result = ExceptionResultResolver.resolve(new RedisConnectionFailureException("offline"));

        assertEquals(ResultEnum.CONFIG_ERROR.getCode(), result.getCode());
    }

    @Test
    void redisSerializationFailureUsesConfigurationErrorInsteadOfGenericPersistenceError() {
        var result = ExceptionResultResolver.resolve(new SerializationException("invalid payload"));

        assertEquals(ResultEnum.CONFIG_ERROR.getCode(), result.getCode());
    }
}
