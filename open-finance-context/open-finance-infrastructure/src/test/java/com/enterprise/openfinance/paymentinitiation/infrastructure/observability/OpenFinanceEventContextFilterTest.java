package com.enterprise.openfinance.paymentinitiation.infrastructure.observability;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class OpenFinanceEventContextFilterTest {

    private final OpenFinanceEventContextFilter filter = new OpenFinanceEventContextFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldExposeValidatedContextDuringRequestAndRestorePreviousContext() throws Exception {
        MDC.put("existing", "preserved");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", "corr-123");
        request.addHeader("X-Causation-ID", "cause-123");
        request.addHeader("X-Tenant-ID", "tenant-123");
        request.addHeader(
                "traceparent",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();
        FilterChain chain = (servletRequest, servletResponse) ->
                observed.set(MDC.getCopyOfContextMap());

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(observed.get())
                .containsEntry("correlationId", "corr-123")
                .containsEntry("causationId", "cause-123")
                .containsEntry("tenantId", "tenant-123")
                .containsEntry("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(MDC.getCopyOfContextMap()).containsExactlyEntriesOf(Map.of("existing", "preserved"));
    }

    @Test
    void shouldIgnoreUnsafeContextValues() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-FAPI-Interaction-ID", "unsafe value with spaces");
        request.addHeader("traceparent", "not-a-traceparent");
        AtomicReference<Map<String, String>> observed = new AtomicReference<>();

        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (servletRequest, servletResponse) -> observed.set(MDC.getCopyOfContextMap())
        );

        assertThat(observed.get()).isNullOrEmpty();
    }
}
