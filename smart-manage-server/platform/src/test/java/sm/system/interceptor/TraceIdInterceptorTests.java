package sm.system.interceptor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

class TraceIdInterceptorTests {
    @AfterEach
    void clearContext() {
        TraceIdUtil.clear();
    }

    @RestController
    static class DownloadController {
        @GetMapping("/stream")
        StreamingResponseBody stream() {
            return output -> output.write(context().getBytes(StandardCharsets.UTF_8));
        }

        @GetMapping("/echo")
        String echo() {
            return context();
        }
    }

    private static String context() {
        return TraceIdUtil.getTraceId() + "/" + MDC.get(TraceIdUtil.TRACE_ID_STRING);
    }

    @Test
    void regularRequestUsesSameTraceForResponseAndMdc() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new DownloadController()).addInterceptors(new TraceIdInterceptor()).build();
        mvc.perform(get("/echo").header("traceId", "request-one")).andExpect(content().string("request-one/request-one"));
        assertNull(TraceIdUtil.getTraceId());
        assertNull(MDC.get(TraceIdUtil.TRACE_ID_STRING));
    }

    @Test
    void streamingKeepsTraceAcrossDispatchAndReleasesOriginalThreadBeforeCompletion() throws Exception {
        var dispatches = new ArrayList<String>();
        var mvc = MockMvcBuilders.standaloneSetup(new DownloadController()).addInterceptors(new TraceIdInterceptor(), new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                dispatches.add(context());
                return true;
            }
        }).build();

        // 不发入站 ID，保证二次分派实际复用初次生成的标识，而非从同一个请求头重复读取。
        var download = mvc.perform(get("/stream")).andExpect(request().asyncStarted()).andReturn();
        assertNull(TraceIdUtil.getTraceId());
        assertNull(MDC.get(TraceIdUtil.TRACE_ID_STRING));
        mvc.perform(get("/echo").header("traceId", "other")).andExpect(content().string("other/other"));
        download.getAsyncResult(5000);
        String generated = dispatches.getFirst();
        String trace = generated.split("/")[0];
        assertEquals(36, trace.length());
        assertEquals(trace + "/" + trace, generated);
        assertEquals(generated, download.getResponse().getContentAsString());
        mvc.perform(asyncDispatch(download));
        assertEquals(List.of(generated, "other/other", generated), dispatches);
        assertNull(TraceIdUtil.getTraceId());
        assertNull(MDC.get(TraceIdUtil.TRACE_ID_STRING));
    }
}
