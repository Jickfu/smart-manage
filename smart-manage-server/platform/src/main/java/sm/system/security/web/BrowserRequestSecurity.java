package sm.system.security.web;

import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;

import sm.infrastructure.web.CorsProperties;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.CsrfTokenManager;
import sm.system.util.ServletUtil;

/** 浏览器 Cookie 认证所需的 Origin 与 CSRF 请求校验。 */
@Component
@RequiredArgsConstructor
public class BrowserRequestSecurity {
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    private final CorsProperties corsProperties;
    private final CsrfTokenManager csrfTokenManager;

    /** 所有非安全方法都必须来自配置的可信前端来源，包括登录前公开接口。 */
    public void validateOrigin() {
        HttpServletRequest request = ServletUtil.getRequest();
        if (isOpenApiRequest(request)) {
            return;
        }
        if (SAFE_METHODS.contains(request.getMethod())) {
            return;
        }
        String origin = request.getHeader("Origin");
        if (origin == null || "null".equals(origin) || !isAllowedOrigin(origin)) {
            throw new BizException(ResultEnum.CSRF_TOKEN_INVALID);
        }
    }

    /** 已认证的非安全方法在 Origin 校验之外还必须提交会话绑定的 CSRF Token。 */
    public void validateCsrfToken() {
        HttpServletRequest request = ServletUtil.getRequest();
        if (isOpenApiRequest(request)) {
            return;
        }
        if (!SAFE_METHODS.contains(request.getMethod())) {
            csrfTokenManager.validateCurrentToken(request.getHeader(CsrfTokenManager.HEADER_NAME));
        }
    }

    private boolean isAllowedOrigin(String origin) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(corsProperties.allowedOrigins());
        return configuration.checkOrigin(origin) != null;
    }

    private boolean isOpenApiRequest(HttpServletRequest request) {
        String contextPath = request.getContextPath();
        String requestUri = request.getRequestURI();
        String path = requestUri.substring(Math.min(contextPath.length(), requestUri.length()));
        return path.equals("/openapi") || path.startsWith("/openapi/");
    }
}
