package sm.domain.sys.monitor.runtime.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AggregateHttpMetricsFilterTests {
    @Test
    void recordsAllRequestsIntoOneLowCardinalityTimer() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AggregateHttpMetricsFilter filter = new AggregateHttpMetricsFilter(registry);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getAttribute(anyString())).thenReturn(null);
        HttpServletResponse response = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        filter.doFilterInternal(request, response, chain);
        filter.doFilterInternal(request, response, chain);
        assertEquals(2, registry.get(AggregateHttpMetricsFilter.METER_NAME).timer().count());
        assertEquals(1, registry.find(AggregateHttpMetricsFilter.METER_NAME).timers().size());
    }
}
