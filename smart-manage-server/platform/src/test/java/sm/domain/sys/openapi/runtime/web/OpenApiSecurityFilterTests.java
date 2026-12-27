package sm.domain.sys.openapi.runtime.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMapping;

import sm.domain.sys.base.basicdata.openapi.BasicDataOpenApiContributor;
import sm.domain.sys.openapi.invocation.controller.OpenApiInvocationController;
import sm.domain.sys.openapi.management.controller.OpenApiManagementController;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class OpenApiSecurityFilterTests {
    private final OpenApiSecurityFilter filter = new OpenApiSecurityFilter(
            mock(sm.system.openapi.OpenApiOperationRegistry.class),
            mock(sm.domain.sys.openapi.management.service.OpenApiRuntimeAccessService.class),
            mock(sm.domain.sys.openapi.runtime.service.OpenApiNonceService.class),
            mock(sm.system.openapi.OpenApiSignatureVerifier.class),
            mock(sm.system.openapi.OpenApiPayloadCipher.class),
            mock(sm.domain.sys.openapi.invocation.service.OpenApiInvocationRecorder.class),
            mock(sm.system.web.ClientIpResolver.class),
            mock(tools.jackson.databind.json.JsonMapper.class));

    @Test
    void managementAndPublishedOperationsUseSeparateRequestChains() {
        String root = OpenApiManagementController.class.getAnnotation(RequestMapping.class).value()[0];
        assertEquals("/sys/openapi", root);
        String contextPath = "/smart-manage-api";
        var management = new MockHttpServletRequest("POST", contextPath + root + "/catalog/test/execute");
        management.setContextPath(contextPath);
        String invocationRoot = OpenApiInvocationController.class.getAnnotation(RequestMapping.class).value()[0];
        assertEquals("/sys/openapi/invocation", invocationRoot);
        var monitor = new MockHttpServletRequest("GET", contextPath + invocationRoot + "/stats");
        monitor.setContextPath(contextPath);
        var published = new MockHttpServletRequest("POST", contextPath + BasicDataOpenApiContributor.PATH);
        published.setContextPath(contextPath);

        assertTrue(filter.shouldNotFilter(management));
        assertTrue(filter.shouldNotFilter(monitor));
        assertFalse(filter.shouldNotFilter(published));
    }

    @Test
    void queryUsesRawValueAndMissingQueryUsesQuestionMark() {
        MockHttpServletRequest withoutQuery = new MockHttpServletRequest("POST", "/openapi/test");
        assertEquals("?", filter.requestQuery(withoutQuery));

        MockHttpServletRequest withQuery = new MockHttpServletRequest("POST", "/openapi/test");
        withQuery.setQueryString("status=ENABLED&value=%2F+raw");
        assertEquals("?status=ENABLED&value=%2F+raw", filter.requestQuery(withQuery));
    }

    @Test
    void contentTypeOnlyAcceptsExactApplicationJson() {
        assertDoesNotThrow(() -> filter.validateContentType("application/json"));
        assertThrows(BizException.class, () -> filter.validateContentType(null));
        assertThrows(BizException.class,
                () -> filter.validateContentType("application/json;charset=UTF-8"));
    }

    @Test
    void timestampWindowRejectsOverflowValuesAndAcceptsInclusiveBoundaries() {
        long now = 1_788_163_200L;

        assertTrue(OpenApiSecurityFilter.isWithinClockSkew(now - 300, now));
        assertTrue(OpenApiSecurityFilter.isWithinClockSkew(now + 300, now));
        assertFalse(OpenApiSecurityFilter.isWithinClockSkew(now - 301, now));
        assertFalse(OpenApiSecurityFilter.isWithinClockSkew(now + 301, now));
        assertFalse(OpenApiSecurityFilter.isWithinClockSkew(Long.MIN_VALUE, now));
        assertFalse(OpenApiSecurityFilter.isWithinClockSkew(Long.MAX_VALUE, now));
    }
}
