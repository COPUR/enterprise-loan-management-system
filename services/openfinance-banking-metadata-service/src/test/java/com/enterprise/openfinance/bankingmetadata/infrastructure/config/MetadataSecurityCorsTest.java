package com.enterprise.openfinance.bankingmetadata.infrastructure.config;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataSecurityCorsTest {

    private final MetadataSecurityConfiguration configuration = new MetadataSecurityConfiguration();

    @Test
    void shouldDenyAllCrossOriginsWhenAllowedOriginsIsEmptyByDefault() throws Exception {
        MetadataSecurityProperties properties = new MetadataSecurityProperties();
        assertThat(properties.getAllowedOrigins()).isEmpty();

        CorsConfigurationSource source = configuration.corsConfigurationSource(properties);
        CorsFilter filter = new CorsFilter(source);

        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/open-finance/v1/metadata/accounts/acc-1");
        request.addHeader("Origin", "https://evil.example.com");
        request.addHeader("Access-Control-Request-Method", "GET");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain noopChain = (req, res) -> {};

        filter.doFilter(request, response, noopChain);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isNull();

        CorsConfiguration cors = source.getCorsConfiguration(request);
        assertThat(cors).isNotNull();
        assertThat(cors.checkOrigin("https://evil.example.com")).isNull();
        assertThat(cors.getAllowCredentials()).isFalse();
    }

    @Test
    void shouldAllowExplicitOriginAndRejectDisallowedOriginWhenConfigured() throws Exception {
        MetadataSecurityProperties properties = new MetadataSecurityProperties();
        properties.setAllowedOrigins(List.of("https://tpp.example.com"));

        CorsConfigurationSource source = configuration.corsConfigurationSource(properties);
        CorsFilter filter = new CorsFilter(source);
        FilterChain noopChain = (req, res) -> {};

        MockHttpServletRequest allowedReq = new MockHttpServletRequest("OPTIONS", "/open-finance/v1/metadata/accounts/acc-1");
        allowedReq.addHeader("Origin", "https://tpp.example.com");
        allowedReq.addHeader("Access-Control-Request-Method", "GET");
        MockHttpServletResponse allowedRes = new MockHttpServletResponse();
        filter.doFilter(allowedReq, allowedRes, noopChain);

        assertThat(allowedRes.getStatus()).isEqualTo(200);
        assertThat(allowedRes.getHeader("Access-Control-Allow-Origin")).isEqualTo("https://tpp.example.com");
        assertThat(allowedRes.getHeader("Access-Control-Allow-Credentials")).isNull();

        MockHttpServletRequest deniedReq = new MockHttpServletRequest("OPTIONS", "/open-finance/v1/metadata/accounts/acc-1");
        deniedReq.addHeader("Origin", "https://evil.example.com");
        deniedReq.addHeader("Access-Control-Request-Method", "GET");
        MockHttpServletResponse deniedRes = new MockHttpServletResponse();
        filter.doFilter(deniedReq, deniedRes, noopChain);

        assertThat(deniedRes.getStatus()).isEqualTo(403);
        assertThat(deniedRes.getHeader("Access-Control-Allow-Origin")).isNull();

        properties.setAllowedOrigins(null);
        assertThat(properties.getAllowedOrigins()).isEmpty();
    }
}
