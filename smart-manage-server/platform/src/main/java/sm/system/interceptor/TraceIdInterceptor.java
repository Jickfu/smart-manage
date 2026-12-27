package sm.system.interceptor;

import java.util.concurrent.Callable;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.async.CallableProcessingInterceptor;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import sm.system.util.TraceIdUtil;

/**
 * 公共链路追踪拦截器
 *
 * @author Chekfu
 */
@Component
public class TraceIdInterceptor implements AsyncHandlerInterceptor, CallableProcessingInterceptor {
    private static final String TRACE_ATTRIBUTE = TraceIdInterceptor.class.getName() + ".traceId";
    private static final String OUTER_TRACE = TraceIdInterceptor.class.getName() + ".outerTrace";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // OpenAPI 过滤器还需在 MVC 返回后封装响应、解析异常和登记调用，链路由过滤器最终清理。
        if (TraceIdUtil.getTraceId() != null) {
            request.setAttribute(OUTER_TRACE, TraceIdUtil.getTraceId());
        }
        // 流式响应完成后 MVC 再次分派同一请求，必须沿用原始标识。
        if (request.getAttribute(TRACE_ATTRIBUTE) instanceof String traceId) {
            TraceIdUtil.setTraceId(traceId);
        } else {
            TraceIdUtil.setTraceId(request);
            request.setAttribute(TRACE_ATTRIBUTE, TraceIdUtil.getTraceId());
            WebAsyncUtils.getAsyncManager(request).registerCallableInterceptor(TRACE_ATTRIBUTE, this);
        }
        return true;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 发起线程在异步交接时已归还容器，不会在此线程收到 afterCompletion。
        releaseDispatch(request);
    }

    @Override
    public <T> void preProcess(NativeWebRequest request, Callable<T> task) {
        TraceIdUtil.setTraceId((String) request.getAttribute(TRACE_ATTRIBUTE, NativeWebRequest.SCOPE_REQUEST));
    }

    @Override
    public <T> void postProcess(NativeWebRequest request, Callable<T> task, Object concurrentResult) {
        TraceIdUtil.clear();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception exception) {
        releaseDispatch(request);
    }

    private void releaseDispatch(HttpServletRequest request) {
        String outer = (String) request.getAttribute(OUTER_TRACE);
        request.removeAttribute(OUTER_TRACE);
        TraceIdUtil.setTraceId(outer);
    }
}
