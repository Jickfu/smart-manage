package sm.system.aop.log;

import java.lang.reflect.Method;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import sm.system.security.context.CurrentOperatorProvider;
import sm.system.util.TraceIdUtil;
import sm.system.web.ClientIpResolver;

/**
 * 业务操作日志 AOP
 *
 * @author Chekfu
 */
@Aspect
@Order(100)
@Component
@Slf4j
@RequiredArgsConstructor
public class BizLogAspect {
    private final JsonMapper jsonMapper;
    private final OperateLogWriter operateLogWriter;
    private final CurrentOperatorProvider currentOperatorProvider;
    private final ClientIpResolver clientIpResolver;

    @Pointcut("@annotation(sm.system.aop.log.BizLog)")
    private void getLogPointCut() {
    }

    @Around("getLogPointCut()")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature methodSignature = (MethodSignature) joinPoint.getSignature();
        Method method = methodSignature.getMethod();
        BizLog bizLog = method.getAnnotation(BizLog.class);
        long t0 = System.currentTimeMillis();

        String ip = null;
        String userAgent = null;
        String requestUri = null;
        String requestMethod = null;
        // 定时任务等非 Web 调用是正常入口，仅在真实 Servlet 请求上下文中读取 HTTP 元数据。
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            try {
                var request = attributes.getRequest();
                ip = clientIpResolver.resolve(request);
                userAgent = request.getHeader("User-Agent");
                requestUri = request.getRequestURI();
                requestMethod = request.getMethod();
            } catch (Exception exception) {
                log.warn("获取请求元数据失败", exception);
            }
        }

        Long userId = currentOperatorProvider.getCurrentUserIdOrNull();
        String username = currentOperatorProvider.getCurrentUsernameOrDefault("未知");

        String params = null;
        if (bizLog.recordRequest()) {
            params = LogPayloadUtil.truncate(
                    LogPayloadUtil.redactJson(serializeArgs(joinPoint.getArgs()), jsonMapper), bizLog.maxParamLen());
        }

        String err = null;
        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Throwable exception) {
            err = exception.getMessage() != null ? LogPayloadUtil.truncate(exception.getMessage(), 2000) : exception.getClass().getSimpleName();
            long ms = System.currentTimeMillis() - t0;
            writeLog(bizLog, joinPoint, false, err, ip, userAgent, requestUri, requestMethod, userId, username, params, null, ms);
            throw exception;
        }
        long duration = System.currentTimeMillis() - t0;
        String body = null;
        if (bizLog.recordResponse()) {
            body = LogPayloadUtil.truncate(
                    LogPayloadUtil.redactJson(serializeObject(result), jsonMapper), bizLog.maxResponseLen());
        }
        writeLog(bizLog, joinPoint, true, null, ip, userAgent, requestUri, requestMethod, userId, username, params, body, duration);
        return result;
    }

    private void writeLog(BizLog bizLog, JoinPoint joinPoint, boolean success, String errorMsg,
            String ip, String userAgent, String requestUri, String requestMethod,
            Long userId, String username, String requestParams, String responseBody, long durationMs) {
        MethodSignature sig = (MethodSignature) joinPoint.getSignature();
        OperateLogPayload payload = new OperateLogPayload(
                bizLog.value(),
                success,
                errorMsg,
                requestMethod,
                requestUri,
                ip,
                userAgent,
                sig.getDeclaringTypeName(),
                sig.getName(),
                durationMs,
                requestParams,
                responseBody,
                userId,
                username,
                TraceIdUtil.getTraceId());
        operateLogWriter.write(payload);
    }

    private String serializeArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return "[]";
        }
        try {
            return jsonMapper.writeValueAsString(args);
        } catch (JacksonException ex) {
            return "[unserializable args]";
        }
    }

    private String serializeObject(Object value) {
        if (value == null) {
            return "null";
        }
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            return "[unserializable response]";
        }
    }
}
