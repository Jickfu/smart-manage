package sm.system.http;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

import sm.infrastructure.http.HttpClientProperties;
import sm.system.util.TraceIdUtil;

/** 后端可信代码使用的通用同步 HTTP 调用组件。 */
@Component
public class HttpClientHelper {
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String JSON_CONTENT_TYPE = "application/json";

    private final HttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final HttpClientProperties properties;

    public HttpClientHelper(HttpClient httpClient, JsonMapper jsonMapper, HttpClientProperties properties) {
        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    public <T> HttpResponseData<T> execute(HttpRequestSpec spec, Class<T> responseType) {
        return executeInternal(spec, bytes -> parseBody(bytes, responseType));
    }

    public <T> HttpResponseData<T> execute(HttpRequestSpec spec,
            ParameterizedTypeReference<T> responseType) {
        JavaType javaType = jsonMapper.getTypeFactory().constructType(responseType.getType());
        return executeInternal(spec, bytes -> jsonMapper.readValue(bytes, javaType));
    }

    private <T> HttpResponseData<T> executeInternal(HttpRequestSpec spec, BodyReader<T> bodyReader) {
        HttpRequest request = buildRequest(spec);
        try {
            HttpResponse<byte[]> response = send(request);
            if (spec.failOnNonSuccess() && !isSuccess(response.statusCode())) {
                throw new ExternalHttpException(ExternalHttpException.FailureType.HTTP_STATUS,
                        response.statusCode(), "目标服务返回 HTTP " + response.statusCode());
            }
            T body = bodyReader.read(response.body());
            return new HttpResponseData<>(response.statusCode(), response.headers().map(), body);
        } catch (ExternalHttpException exception) {
            throw exception;
        } catch (HttpTimeoutException | TimeoutException exception) {
            throw new ExternalHttpException(ExternalHttpException.FailureType.TIMEOUT,
                    "请求目标服务超时", exception);
        } catch (ConnectException exception) {
            throw new ExternalHttpException(ExternalHttpException.FailureType.CONNECTION,
                    "无法连接目标服务", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ExternalHttpException(ExternalHttpException.FailureType.INTERRUPTED,
                    "请求目标服务被中断", exception);
        } catch (IOException exception) {
            // HttpClient 会把订阅器的业务拒绝包装为 IOException，保留安全且明确的超限分类。
            Throwable cause = exception.getCause();
            while (cause != null) {
                if (cause instanceof ExternalHttpException failure) {
                    throw failure;
                }
                cause = cause.getCause();
            }
            throw new ExternalHttpException(ExternalHttpException.FailureType.CONNECTION,
                    "读取目标服务响应失败", exception);
        } catch (Exception exception) {
            throw new ExternalHttpException(ExternalHttpException.FailureType.RESPONSE_PARSE,
                    "解析目标服务响应失败", exception);
        }
    }

    private HttpResponse<byte[]> send(HttpRequest request) throws InterruptedException, IOException, TimeoutException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        // JDK 21 收到响应头后仍可能长时间等候正文，发送和接收共用一次请求的时间预算。
        long budget = TimeUnit.NANOSECONDS.convert(request.timeout().orElseThrow());
        long started = System.nanoTime();
        var pending = httpClient.sendAsync(request, info -> createResponseBodySubscriber(request, info));
        try {
            return pending.get(budget - (System.nanoTime() - started), TimeUnit.NANOSECONDS);
        } catch (TimeoutException | InterruptedException exception) {
            pending.cancel(true);
            throw exception;
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof IOException failure) {
                throw failure;
            }
            throw new IOException("读取目标服务响应失败", exception.getCause());
        }
    }

    HttpResponse.BodySubscriber<byte[]> createResponseBodySubscriber(
            HttpRequest request, HttpResponse.ResponseInfo info) {
        int status = info.statusCode();
        boolean bodyless = request.method().equals("HEAD")
                || (status >= 100 && status < 200)
                || status == 204 || status == 205 || status == 304;
        // HEAD/304 的 Content-Length 可以表示资源长度；无正文响应不能据此拒绝。
        // 只跳过声明长度预判，仍使用同一订阅器限制实际接收字节。
        long declaredBytes = bodyless ? -1 : info.headers().firstValueAsLong("Content-Length").orElse(-1);
        return new BoundedHttpBodySubscriber(properties.getMaxResponseBytes(), declaredBytes);
    }

    private HttpRequest buildRequest(HttpRequestSpec spec) {
        try {
            URI uri = appendQueryParams(spec.uri(), spec.queryParams());
            Duration timeout = spec.timeout() == null ? properties.getRequestTimeout() : spec.timeout();
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(timeout);
            spec.headers().forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
            addTraceId(builder, spec.headers());
            builder.method(spec.method(), createBodyPublisher(builder, spec));
            return builder.build();
        } catch (ExternalHttpException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ExternalHttpException(ExternalHttpException.FailureType.REQUEST_BUILD,
                    "构造 HTTP 请求失败", exception);
        }
    }

    private HttpRequest.BodyPublisher createBodyPublisher(HttpRequest.Builder builder, HttpRequestSpec spec)
            throws IOException {
        Object body = spec.body();
        if (body == null) {
            return HttpRequest.BodyPublishers.noBody();
        }
        if (body instanceof byte[] bytes) {
            return HttpRequest.BodyPublishers.ofByteArray(bytes);
        }
        if (body instanceof String text) {
            return HttpRequest.BodyPublishers.ofString(text, StandardCharsets.UTF_8);
        }
        if (!containsHeader(spec.headers(), CONTENT_TYPE)) {
            builder.header(CONTENT_TYPE, JSON_CONTENT_TYPE);
        }
        return HttpRequest.BodyPublishers.ofByteArray(jsonMapper.writeValueAsBytes(body));
    }

    @SuppressWarnings("unchecked")
    private <T> T parseBody(byte[] body, Class<T> responseType) throws IOException {
        if (responseType == Void.class) {
            return null;
        }
        if (responseType == byte[].class) {
            return (T) body;
        }
        if (responseType == String.class) {
            return (T) new String(body, StandardCharsets.UTF_8);
        }
        return jsonMapper.readValue(body, responseType);
    }

    private URI appendQueryParams(URI uri, Map<String, List<String>> queryParams) {
        if (queryParams.isEmpty()) {
            return uri;
        }
        // 保留原 URI 的转义和参数次序（包括交错的同名参数），只编码本次新增的名称和值。
        StringJoiner added = new StringJoiner("&");
        queryParams.forEach((name, values) -> {
            String encodedName = UriUtils.encode(name, StandardCharsets.UTF_8);
            values.forEach(value -> added.add(encodedName + "=" + UriUtils.encode(value, StandardCharsets.UTF_8)));
        });
        String raw = uri.toASCIIString();
        int fragment = raw.indexOf('#');
        int end = fragment < 0 ? raw.length() : fragment;
        String query = uri.getRawQuery();
        String separator = query == null ? "?" : query.isEmpty() ? "" : "&";
        return URI.create(raw.substring(0, end) + separator + added + raw.substring(end));
    }

    private void addTraceId(HttpRequest.Builder builder, Map<String, List<String>> headers) {
        String traceId = TraceIdUtil.getTraceId();
        if (traceId != null && !traceId.isBlank() && !containsHeader(headers, TraceIdUtil.TRACE_ID_STRING)) {
            builder.header(TraceIdUtil.TRACE_ID_STRING, traceId);
        }
    }

    private boolean containsHeader(Map<String, List<String>> headers, String expectedName) {
        String normalizedName = expectedName.toLowerCase(Locale.ROOT);
        return headers.keySet().stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .anyMatch(normalizedName::equals);
    }

    private boolean isSuccess(int statusCode) {
        return statusCode >= 200 && statusCode < 300;
    }

    @FunctionalInterface
    private interface BodyReader<T> {
        T read(byte[] body) throws Exception;
    }
}
