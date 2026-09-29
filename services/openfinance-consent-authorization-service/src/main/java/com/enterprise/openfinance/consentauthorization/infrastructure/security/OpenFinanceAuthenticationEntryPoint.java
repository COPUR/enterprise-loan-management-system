package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Answers unauthenticated calls to the Open Finance API with 401 and a DPoP challenge (RFC 9449 section 7.1).
 * <p>
 * Not a Spring bean on purpose: {@code InternalBearerAuthenticationFilter} injects the single
 * {@link AuthenticationEntryPoint} bean by type. Token and proof validation failures are answered by
 * Spring Security's DPoP failure handler, which sets the {@code error} attribute of the challenge.
 */
public final class OpenFinanceAuthenticationEntryPoint implements AuthenticationEntryPoint {

    static final String DPOP_CHALLENGE = "DPoP algs=\"PS256 ES256\"";
    static final String CORRELATION_ID_KEY = "correlationId";

    private final ObjectMapper objectMapper;

    public OpenFinanceAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, DPOP_CHALLENGE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorResponse error = ErrorResponse.of("UNAUTHORIZED", "Unauthorized", MDC.get(CORRELATION_ID_KEY));
        response.getWriter().write(objectMapper.writeValueAsString(error));
    }
}
