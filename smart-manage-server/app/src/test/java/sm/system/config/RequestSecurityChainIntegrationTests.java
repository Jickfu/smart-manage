package sm.system.config;

import java.util.Map;

import cn.dev33.satoken.filter.SaServletFilter;
import cn.dev33.satoken.filter.SaTokenContextFilterForJakartaServlet;
import cn.dev33.satoken.spring.SaTokenContextRegister;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.motto.controller.MottoController;
import sm.domain.sys.base.motto.service.MottoService;
import sm.system.interceptor.TraceIdInterceptor;
import sm.system.response.Result;
import sm.system.security.config.SaTokenConfig;
import sm.system.security.web.BrowserRequestSecurity;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 验证实际 Servlet Filter、MVC Interceptor 与统一响应的关键组合，不依赖数据库或 Redis。 */
class RequestSecurityChainIntegrationTests {

    private MockMvc mockMvc;

    @Test
    void classAndComposedIgnoreAnnotationsSkipLoginButStillRunOriginGuard() throws Exception {
        new SaTokenContextRegister();
        var controller = new ClassPublicController();
        var composed = new ComposedPublicController();
        var mapping = new RequestMappingHandlerMapping();
        var classMethod = ClassPublicController.class.getDeclaredMethod("endpoint");
        var composedMethod = ComposedPublicController.class.getDeclaredMethod("endpoint");
        mapping.registerMapping(org.springframework.web.servlet.mvc.method.RequestMappingInfo
                .paths("/class-public").build(), controller, classMethod);
        mapping.registerMapping(org.springframework.web.servlet.mvc.method.RequestMappingInfo
                .paths("/composed-public").build(), composed, composedMethod);
        var originGuard = mock(BrowserRequestSecurity.class);
        var config = new SaTokenConfig(mapping, JsonMapper.builder().build(), originGuard,
                mock(sm.system.security.SessionCredentialGuard.class));
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[0]);
        var publicMvc = MockMvcBuilders.standaloneSetup(controller, composed, new TestController())
                .addFilters(new SaTokenContextFilterForJakartaServlet(), config.getSaServletFilter()).build();
        publicMvc.perform(get("/class-public")).andExpect(jsonPath("$.code").value(0));
        publicMvc.perform(get("/composed-public")).andExpect(jsonPath("$.code").value(0));
        publicMvc.perform(get("/protected-test")).andExpect(jsonPath("$.code").value(100401));
        org.mockito.Mockito.doThrow(new sm.system.exception.BizException(
                sm.system.response.ResultEnum.CSRF_TOKEN_INVALID)).when(originGuard).validateOrigin();
        publicMvc.perform(get("/class-public")).andExpect(jsonPath("$.code").value(100419));
    }

    @Test
    void publicMethodDoesNotExemptAnotherHttpMethodOnSamePath() throws Exception {
        new SaTokenContextRegister();
        var controller = new MixedController();
        var mapping = new RequestMappingHandlerMapping();
        for (var method : MixedController.class.getDeclaredMethods()) {
            var verb = method.getName().equals("read")
                    ? org.springframework.web.bind.annotation.RequestMethod.GET
                    : org.springframework.web.bind.annotation.RequestMethod.POST;
            mapping.registerMapping(org.springframework.web.servlet.mvc.method.RequestMappingInfo
                    .paths("/mixed").methods(verb).build(), controller, method);
        }
        var config = new SaTokenConfig(mapping, JsonMapper.builder().build(),
                mock(BrowserRequestSecurity.class), mock(sm.system.security.SessionCredentialGuard.class));
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[0]);
        var mixedMvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(new SaTokenContextFilterForJakartaServlet(), config.getSaServletFilter()).build();
        mixedMvc.perform(get("/mixed")).andExpect(jsonPath("$.code").value(0));
        mixedMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/mixed"))
                .andExpect(jsonPath("$.code").value(100401));
    }

    @Test
    void unsupportedHttpMethodKeepsBadRequestMeaning() throws Exception {
        new SaTokenContextRegister();
        var controller = new ClassPublicController();
        var mapping = new RequestMappingHandlerMapping();
        mapping.registerMapping(org.springframework.web.servlet.mvc.method.RequestMappingInfo
                .paths("/class-public").methods(org.springframework.web.bind.annotation.RequestMethod.GET)
                .build(), controller, ClassPublicController.class.getDeclaredMethod("endpoint"));
        var config = new SaTokenConfig(mapping, JsonMapper.builder().build(),
                mock(BrowserRequestSecurity.class), mock(sm.system.security.SessionCredentialGuard.class));
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[0]);
        var publicMvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(new SaTokenContextFilterForJakartaServlet(), config.getSaServletFilter()).build();
        publicMvc.perform(get("/class-public")).andExpect(jsonPath("$.code").value(0));
        publicMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/class-public"))
                .andExpect(jsonPath("$.code").value(100400))
                .andExpect(jsonPath("$.msg").value("错误的请求：不支持当前请求方式：POST"));
    }

    @RestController
    private static class MixedController {
        @cn.dev33.satoken.annotation.SaIgnore
        @GetMapping("/mixed")
        Result<String> read() {
            return Result.success("public");
        }

        @org.springframework.web.bind.annotation.PostMapping("/mixed")
        Result<String> write() {
            return Result.success("private");
        }
    }

    @cn.dev33.satoken.annotation.SaIgnore
    @RestController
    private static class ClassPublicController {
        @GetMapping("/class-public")
        Result<String> endpoint() {
            return Result.success("public");
        }
    }

    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
    @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE)
    @cn.dev33.satoken.annotation.SaIgnore
    private @interface PublicEndpoint {
    }

    @PublicEndpoint
    @RestController
    private static class ComposedPublicController {
        @GetMapping("/composed-public")
        Result<String> endpoint() {
            return Result.success("public");
        }
    }

    @Test
    void persistentGenerationGuardRejectsOldSessionAndPreservesDatabaseFailureMeaning() throws Exception {
        new SaTokenContextRegister();
        var handlerMapping = mock(RequestMappingHandlerMapping.class);
        when(handlerMapping.getHandlerMethods()).thenReturn(Map.of());
        var userMapper = mock(sm.domain.sys.base.user.mapper.UserMapper.class);
        var guard = new sm.system.security.SessionCredentialGuard(
                new sm.domain.sys.base.user.service.UserSessionStateVerifier(userMapper),
                new sm.system.security.context.CurrentUserContext());
        var config = new SaTokenConfig(handlerMapping, JsonMapper.builder().build(),
                mock(BrowserRequestSecurity.class), guard);
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[]{"/public-test"});
        var protectedMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .addFilters(new SaTokenContextFilterForJakartaServlet(), config.getSaServletFilter()).build();
        var session = mock(cn.dev33.satoken.session.SaSession.class);
        var logic = mock(cn.dev33.satoken.stp.StpLogic.class);
        when(logic.getTokenSession(false)).thenReturn(session);
        when(session.get(sm.system.security.SessionCredentialGuard.GENERATION_CLAIM)).thenReturn("1");
        var user = new sm.domain.sys.base.user.model.entity.UserEntity();
        user.setEnabled(true);
        user.setCredentialGeneration(2L);
        when(userMapper.selectSecurityState(1L)).thenReturn(user);
        // 仅替换登录存储，实际过滤器、代际守卫和持久状态判定均参与请求。
        try (var authentication = org.mockito.Mockito.mockStatic(cn.dev33.satoken.stp.StpUtil.class)) {
            authentication.when(cn.dev33.satoken.stp.StpUtil::getStpLogic).thenReturn(logic);
            authentication.when(cn.dev33.satoken.stp.StpUtil::getLoginIdAsLong).thenReturn(1L);
            protectedMvc.perform(get("/protected-test")).andExpect(jsonPath("$.code").value(100401));
            when(session.get(sm.system.security.SessionCredentialGuard.GENERATION_CLAIM)).thenReturn("2");
            protectedMvc.perform(get("/protected-test")).andExpect(jsonPath("$.data").value("secret"));
            when(userMapper.selectSecurityState(1L)).thenThrow(new IllegalStateException("database unavailable"));
            protectedMvc.perform(get("/protected-test")).andExpect(jsonPath("$.code").value(100500));
        }
    }

    @Test
    void unassignedSessionCanUsePersonalEndpointButCannotEnterOrganizationEndpoint() throws Exception {
        new SaTokenContextRegister();
        var controller = new TestController();
        var handlerMapping = new RequestMappingHandlerMapping();
        for (String name : new String[]{"personalEndpoint", "protectedEndpoint"}) {
            String path = name.equals("personalEndpoint") ? "/personal-test" : "/protected-test";
            handlerMapping.registerMapping(org.springframework.web.servlet.mvc.method.RequestMappingInfo
                    .paths(path).methods(org.springframework.web.bind.annotation.RequestMethod.GET).build(),
                    controller, TestController.class.getDeclaredMethod(name));
        }
        // 头像入口对无主职的登录用户也可用，管理接口仍须通过组织与管理员校验。
        var mottoService = mock(MottoService.class);
        when(mottoService.current()).thenReturn("当下的一句箴言");
        var mottoController = new MottoController(mottoService);
        for (var method : MottoController.class.getDeclaredMethods()) {
            var mapping = method.getAnnotation(PostMapping.class);
            if (mapping != null) {
                handlerMapping.registerMapping(org.springframework.web.servlet.mvc.method.RequestMappingInfo
                        .paths(mapping.value()).methods(org.springframework.web.bind.annotation.RequestMethod.POST).build(),
                        mottoController, method);
            }
        }
        var guard = new sm.system.security.SessionCredentialGuard(
                mock(sm.system.security.AuthenticatedSessionStateVerifier.class),
                new sm.system.security.context.CurrentUserContext());
        var config = new SaTokenConfig(handlerMapping, JsonMapper.builder().build(),
                mock(BrowserRequestSecurity.class), guard);
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[0]);
        var browser = MockMvcBuilders.standaloneSetup(controller, mottoController)
                .addFilters(new SaTokenContextFilterForJakartaServlet(), config.getSaServletFilter()).build();
        var session = mock(cn.dev33.satoken.session.SaSession.class);
        var logic = mock(cn.dev33.satoken.stp.StpLogic.class);
        when(logic.getTokenSession(false)).thenReturn(session);
        when(session.get(sm.system.security.SessionCredentialGuard.GENERATION_CLAIM)).thenReturn("0");
        try (var authentication = org.mockito.Mockito.mockStatic(cn.dev33.satoken.stp.StpUtil.class)) {
            authentication.when(cn.dev33.satoken.stp.StpUtil::getStpLogic).thenReturn(logic);
            authentication.when(cn.dev33.satoken.stp.StpUtil::getTokenSession).thenReturn(session);
            authentication.when(cn.dev33.satoken.stp.StpUtil::getLoginIdAsLong).thenReturn(1L);
            browser.perform(get("/personal-test")).andExpect(jsonPath("$.data").value("personal"));
            browser.perform(post("/sys/base/motto/current")).andExpect(jsonPath("$.data").value("当下的一句箴言"));
            browser.perform(post("/sys/base/motto/listPage")).andExpect(jsonPath("$.code").value(100403));
            browser.perform(get("/protected-test")).andExpect(jsonPath("$.code").value(100403));
            when(session.get("orgId")).thenReturn(1L);
            browser.perform(get("/protected-test")).andExpect(jsonPath("$.data").value("secret"));
        }
    }

    @BeforeEach
    void setUp() {
        new SaTokenContextRegister();
        RequestMappingHandlerMapping handlerMapping = mock(RequestMappingHandlerMapping.class);
        when(handlerMapping.getHandlerMethods()).thenReturn(Map.of());
        BrowserRequestSecurity browserRequestSecurity = mock(BrowserRequestSecurity.class);
        SaTokenConfig config = new SaTokenConfig(
                handlerMapping, JsonMapper.builder().build(), browserRequestSecurity, mock(sm.system.security.SessionCredentialGuard.class));
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[]{"/public-test"});
        SaServletFilter filter = config.getSaServletFilter();
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .addFilters(new SaTokenContextFilterForJakartaServlet(), filter)
                .addInterceptors(new TraceIdInterceptor())
                .build();
    }

    @Test
    void publicRequestPassesFilterAndCarriesTraceId() throws Exception {
        mockMvc.perform(get("/public-test").header("traceId", "trace-test-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value("trace-test-1"));
    }

    @Test
    void protectedRequestWithoutLoginIsRejectedByFilter() throws Exception {
        mockMvc.perform(get("/protected-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100401))
                .andExpect(jsonPath("$.feedbackLevel").value("ERROR"));
    }

    @Test
    void brokenMapperStillReturnsACompleteSafeFailureEnvelope() throws Exception {
        RequestMappingHandlerMapping handlerMapping = mock(RequestMappingHandlerMapping.class);
        when(handlerMapping.getHandlerMethods()).thenReturn(Map.of());
        JsonMapper mapper = mock(JsonMapper.class);
        when(mapper.writeValueAsString(any())).thenThrow(new IllegalStateException("sensitive detail"));
        SaTokenConfig config = new SaTokenConfig(handlerMapping, mapper, mock(BrowserRequestSecurity.class), mock(sm.system.security.SessionCredentialGuard.class));
        ReflectionTestUtils.setField(config, "noNeedLogin", new String[]{"/public-test"});
        var failingMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .addFilters(new SaTokenContextFilterForJakartaServlet(), config.getSaServletFilter()).build();
        failingMvc.perform(get("/protected-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100500))
                .andExpect(jsonPath("$.msg").value("系统异常，请稍候再试"))
                .andExpect(jsonPath("$.feedbackLevel").value("ERROR"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.traceId").value(org.hamcrest.Matchers.nullValue()));
    }

    @RestController
    private static class TestController {
        @GetMapping("/public-test")
        Result<String> publicEndpoint() {
            return Result.success("ok");
        }

        @sm.system.security.authorization.PersonalSessionAllowed
        @GetMapping("/personal-test")
        Result<String> personalEndpoint() {
            return Result.success("personal");
        }

        @GetMapping("/protected-test")
        Result<String> protectedEndpoint() {
            return Result.success("secret");
        }
    }
}
