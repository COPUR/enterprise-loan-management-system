package com.amanahfi.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityHeadersFilterTest {

    private final SecurityHeadersFilter filter = new SecurityHeadersFilter();

    @Test
    void addsRequiredHeadersBeforeResponseCommit() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/payments").build());

        filter.filter(exchange, current -> current.getResponse().setComplete()).block();

        HttpHeaders headers = exchange.getResponse().getHeaders();
        assertThat(headers.getFirst("X-XSS-Protection")).isEqualTo("1; mode=block");
        assertThat(headers.getFirst("Content-Security-Policy")).contains("default-src 'self'");
        assertThat(headers.getFirst("X-Permitted-Cross-Domain-Policies")).isEqualTo("none");
        assertThat(headers.getFirst("Permissions-Policy")).contains("payment=()");
    }

    @Test
    void preservesAnExistingSecurityHeader() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/payments").build());
        exchange.getResponse().getHeaders().set("Content-Security-Policy", "default-src 'none'");

        filter.filter(exchange, current -> current.getResponse().setComplete()).block();

        assertThat(exchange.getResponse().getHeaders().getFirst("Content-Security-Policy"))
                .isEqualTo("default-src 'none'");
    }
}
