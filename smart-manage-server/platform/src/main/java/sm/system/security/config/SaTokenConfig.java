package sm.system.security.config;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.annotation.SaIgnore;
import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.context.model.SaCookie;
import cn.dev33.satoken.filter.SaServletFilter;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

import sm.system.exception.ExceptionResultResolver;
import sm.system.response.ResultEnum;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.authorization.PersonalSessionAllowed;
import sm.system.security.web.BrowserRequestSecurity;

/**
 * Sa-Token 全局过滤器
 *
 * @author Chekfu
 */
@Configuration
@Slf4j
@RequiredArgsConstructor
public class SaTokenConfig {
    // 序列化器失效时必须脱离原转换链；禁止拼入异常正文或未经编码的诊断字段。
    private static final String SERIALIZATION_FAILURE_JSON = "{\"code\":100500,\"msg\":\"系统异常，请稍候再试\",\"data\":null,\"traceId\":null,\"feedbackLevel\":\"ERROR\"}";
    private final RequestMappingHandlerMapping requestMappingHandlerMapping;
    private final JsonMapper jsonMapper;
    private final BrowserRequestSecurity browserRequestSecurity;
    private final SessionCredentialGuard sessionCredentialGuard;
    @Value("${smart-manage.system.security.no-need-login}")
    private String[] noNeedLogin;
    @Bean
    public SaServletFilter getSaServletFilter() {
        return new SaServletFilter()
                // 拦截所有，放行ico
                .addInclude("/**").addExclude("/favicon.ico", "/openapi/**")
                // 认证函数: 每次请求执行
                .setAuth(obj -> {
                    SaRouter.match("/**")
                            .notMatch(noNeedLogin)
                            .check(router -> {
                                HandlerMethod handler = resolveHandler();
                                if (hasHandlerAnnotation(handler, SaIgnore.class)) {
                                    return;
                                }
                                StpUtil.checkLogin();
                                sessionCredentialGuard.checkCurrent();
                                browserRequestSecurity.validateCsrfToken();
                                if (handler != null && !hasHandlerAnnotation(handler, PersonalSessionAllowed.class)) {
                                    sessionCredentialGuard.requireOrganization();
                                }
                            });
                })
                .setBeforeAuth(obj -> {
                    browserRequestSecurity.validateOrigin();
                    // ---------- 设置一些安全响应头 ----------
                    // SaHolder.getResponse()
                    // // 是否可以在iframe显示视图： DENY=不可以 | SAMEORIGIN=同域下可以 | ALLOW-FROM uri=指定域名下可以
                    // .setHeader("X-Frame-Options", "SAMEORIGIN")
                    // // 是否启用浏览器默认XSS防护： 0=禁用 | 1=启用 | 1; mode=block 启用, 并在检查到XSS攻击时，停止渲染页面
                    // .setHeader("X-XSS-Protection", "1; mode=block")
                    // // 禁用浏览器内容嗅探
                    // .setHeader("X-Content-Type-Options", "nosniff")
                    // // 允许指定域访问跨域资源
                    // .setHeader("Access-Control-Allow-Origin", allowedOrigins)
                    // // 允许所有请求方式
                    // .setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS")
                    // // 有效时间
                    // .setHeader("Access-Control-Max-Age", "3600")
                    // // 允许的header参数
                    // .setHeader("Access-Control-Allow-Headers", "*");
                    // // 如果是预检请求，则立即返回到前端
                    // SaRouter.match(SaHttpMethod.OPTIONS)
                    // // OPTIONS预检请求，不做处理
                    // .free(router -> {
                    // })
                    // .back();
                })
                .setError(exception -> {
                    // 设置响应头
                    SaHolder.getResponse().setHeader("Content-Type", "application/json;charset=UTF-8");
                    // 处理异常
                    try {
                        var result = ExceptionResultResolver.resolve(exception);
                        if (ResultEnum.UNAUTHORIZED.getCode() == result.getCode()) {
                            clearAuthenticationCookie();
                        }
                        return jsonMapper.writeValueAsString(result);
                    } catch (Exception ex) {
                        return SERIALIZATION_FAILURE_JSON;
                    }
                });
    }

    /** 认证失败时覆盖同路径 Cookie，避免浏览器持续提交已失效凭证。 */
    private void clearAuthenticationCookie() {
        var cookieConfig = SaManager.getConfig().getCookie();
        SaHolder.getResponse().addCookie(new SaCookie()
                .setName(SaManager.getConfig().getTokenName())
                .setValue(null)
                .setMaxAge(0)
                .setDomain(cookieConfig.getDomain())
                .setPath(cookieConfig.getPath())
                .setSecure(cookieConfig.getSecure())
                .setHttpOnly(cookieConfig.getHttpOnly())
                .setSameSite(cookieConfig.getSameSite()));
    }

    /** 按实际 MVC 目标识别声明，避免公开 GET 路径同时放行同路径的受保护 POST。 */
    // Filter 回调不声明受检异常；保留 MVC 原始异常类型，交由统一响应解析器分类。
    @SneakyThrows(Exception.class)
    private HandlerMethod resolveHandler() {
        var chain = requestMappingHandlerMapping.getHandler(sm.system.util.ServletUtil.getRequest());
        return chain != null && chain.getHandler() instanceof HandlerMethod handler ? handler : null;
    }

    private boolean hasHandlerAnnotation(HandlerMethod handler,
            Class<? extends java.lang.annotation.Annotation> annotation) {
        return handler != null && (AnnotatedElementUtils.hasAnnotation(handler.getMethod(), annotation)
                || AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), annotation));
    }
}
