package sm.domain.sys.openapi.invocation.service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.openapi.invocation.mapper.OpenApiInvocationLogMapper;
import sm.domain.sys.openapi.invocation.model.entity.OpenApiInvocationLogEntity;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OpenApiInvocationRecorderTests {
    private final OpenApiInvocationLogMapper mapper = mock(OpenApiInvocationLogMapper.class);
    private final OpenApiInvocationRecorder recorder = new OpenApiInvocationRecorder(mapper, JsonMapper.builder().build());

    @Test
    void authenticationFailureNeverPersistsEvenAccidentallySuppliedBodies() {
        recorder.record(command("AUTHENTICATION_FAILED", "{\"name\":\"未认证数据\"}", "{\"code\":100401}"));

        var capture = ArgumentCaptor.forClass(OpenApiInvocationLogEntity.class);
        verify(mapper).insert(capture.capture());
        assertNull(capture.getValue().getRequestBody());
        assertNull(capture.getValue().getResponseBody());
        assertEquals(Boolean.FALSE, capture.getValue().getRequestBodyTruncated());
    }

    @Test
    void malformedProtocolPayloadIsOmittedAndSafeResultCanStillBeRecorded() {
        recorder.record(command("BUSINESS_FAILED", "{\"token\":\"must-not-persist\"", "{\"code\":100400,\"data\":null}"));

        var capture = ArgumentCaptor.forClass(OpenApiInvocationLogEntity.class);
        verify(mapper).insert(capture.capture());
        assertNull(capture.getValue().getRequestBody());
        assertEquals("{\"code\":100400,\"data\":null}", capture.getValue().getResponseBody());
    }

    @Test
    void persistenceOrSanitizerFailureCannotReplaceBusinessResponse() {
        doThrow(new IllegalStateException("数据库暂不可用")).when(mapper).insert(any(OpenApiInvocationLogEntity.class));
        assertDoesNotThrow(() -> recorder.record(command("SUCCESS", "{\"categoryNumber\":\"test\"}", "{\"code\":0}")));

        JsonMapper unavailableMapper = mock(JsonMapper.class);
        doThrow(new IllegalStateException("脱敏依赖暂不可用")).when(unavailableMapper).readerFor(any(Class.class));
        var guardedRecorder = new OpenApiInvocationRecorder(mock(OpenApiInvocationLogMapper.class), unavailableMapper);
        assertDoesNotThrow(() -> guardedRecorder.record(command("SUCCESS", "{\"password\":\"private-value\"}", "{\"code\":0}")));
    }

    private OpenApiInvocationRecorder.RecordCommand command(String resultType, String requestBody, String responseBody) {
        return new OpenApiInvocationRecorder.RecordCommand(LocalDateTime.of(2026, 12, 2, 9, 0), 10L,
                "partner", "sm_test_key", "test.operation", "request-test", "trace-test", "127.0.0.1",
                resultType, 0, 1, requestBody.length(), responseBody.length(), null,
                requestBody.getBytes(StandardCharsets.UTF_8), responseBody.getBytes(StandardCharsets.UTF_8));
    }
}
