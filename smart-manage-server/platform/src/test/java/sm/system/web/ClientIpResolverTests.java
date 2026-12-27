package sm.system.web;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientIpResolverTests {

    @Test
    void untrustedDirectSourceCannotSpoofForwardedHeader() {
        ClientIpResolver resolver = resolver("10.0.0.0/8");
        HttpServletRequest request = request("203.0.113.8", "198.51.100.9");

        assertEquals("203.0.113.8", resolver.resolve(request));
    }

    @Test
    void trustedProxyChainReturnsRightmostUntrustedClient() {
        ClientIpResolver resolver = resolver("10.0.0.0/8", "192.168.0.0/16");
        HttpServletRequest request = request("10.0.0.5", "203.0.113.8, 198.51.100.9, 192.168.1.10");

        assertEquals("198.51.100.9", resolver.resolve(request));
    }

    @Test
    void fullyTrustedChainReturnsTheOriginalAddress() {
        ClientIpResolver resolver = resolver("10.0.0.0/8");
        assertEquals("10.0.0.7", resolver.resolve(request("10.0.0.5", "10.0.0.7, 10.0.0.8")));
    }

    @Test
    void trustedIpv6ProxyChainUsesTheSameStrictAddressRules() {
        ClientIpResolver resolver = resolver("2001:db8:1::/48");
        HttpServletRequest request = request("2001:db8:1::5", "2001:db8:2::9, 2001:db8:1::10");

        assertEquals("2001:db8:2::9", resolver.resolve(request));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"attacker.example", "198.51.100.9, attacker.example, 10.0.0.8",
            "attacker.example, 198.51.100.9, 10.0.0.8", ",", "198.51.100.9,", ", 198.51.100.9"})
    void missingHeaderOrAnyInvalidHopRejectsEntireForwardedChain(String forwardedFor) {
        ClientIpResolver resolver = resolver("10.0.0.0/8");
        assertEquals("10.0.0.5", resolver.resolve(request("10.0.0.5", forwardedFor)));
    }

    @Test
    void invalidTrustedProxyConfigurationFailsFast() {
        assertThrows(IllegalArgumentException.class, () -> resolver("proxy.example/24"));
    }

    private ClientIpResolver resolver(String... cidrs) {
        TrustedProxyProperties properties = new TrustedProxyProperties();
        properties.setCidrs(List.of(cidrs));
        return new ClientIpResolver(properties);
    }

    private HttpServletRequest request(String remoteAddress, String forwardedFor) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn(remoteAddress);
        when(request.getHeader("X-Forwarded-For")).thenReturn(forwardedFor);
        return request;
    }
}
