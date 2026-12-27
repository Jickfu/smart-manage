package sm.domain.sys.openapi.invocation.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.openapi.invocation.mapper.OpenApiInvocationLogMapper;
import sm.domain.sys.openapi.invocation.model.entity.OpenApiInvocationLogEntity;

/** 调用审计写入器；日志故障不覆盖已形成的业务响应。 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OpenApiInvocationRecorder {
    private final OpenApiInvocationLogMapper mapper;
    private final JsonMapper jsonMapper;

    public void record(RecordCommand command) {
        try {
            OpenApiInvocationLogEntity entity = new OpenApiInvocationLogEntity();
            entity.setRequestTime(command.requestTime());
            entity.setApplicationId(command.applicationId());
            entity.setApplicationNumber(command.applicationNumber());
            entity.setCredentialKeyId(command.credentialKeyId());
            entity.setOperationKey(command.operationKey());
            entity.setRequestId(command.requestId());
            entity.setTraceId(command.traceId());
            entity.setClientIp(command.clientIp());
            entity.setResultType(command.resultType());
            entity.setResultCode(command.resultCode());
            entity.setDurationMs(command.durationMs());
            entity.setRequestBytes(command.requestBytes());
            entity.setResponseBytes(command.responseBytes());
            entity.setErrorMessage(limit(command.errorMessage(), 500));
            // 认证失败没有可信业务正文；即使上游误传也不能持久化。
            boolean authenticated = !"AUTHENTICATION_FAILED".equals(command.resultType());
            OpenApiLogPayloadSanitizer.Snapshot requestPayload = OpenApiLogPayloadSanitizer.sanitize(
                    authenticated ? command.requestBody() : null, jsonMapper);
            OpenApiLogPayloadSanitizer.Snapshot responsePayload = OpenApiLogPayloadSanitizer.sanitize(
                    authenticated ? command.responseBody() : null, jsonMapper);
            entity.setRequestBody(requestPayload.body());
            entity.setResponseBody(responsePayload.body());
            entity.setRequestBodyTruncated(requestPayload.truncated());
            entity.setResponseBodyTruncated(responsePayload.truncated());
            mapper.insert(entity);
        } catch (RuntimeException exception) {
            // 异常信息可能携带驱动参数或 JSON 片段，不把原始异常正文写入诊断日志。
            log.error("OpenAPI 调用审计写入失败: requestId={}, operationKey={}, errorType={}",
                    command.requestId(), command.operationKey(), exception.getClass().getSimpleName());
        }
    }

    private String limit(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public record RecordCommand(java.time.LocalDateTime requestTime, Long applicationId,
            String applicationNumber, String credentialKeyId,
            String operationKey, String requestId, String traceId,
            String clientIp, String resultType, Integer resultCode,
            long durationMs, int requestBytes, int responseBytes,
            String errorMessage, byte[] requestBody, byte[] responseBody) {
    }
}
