package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Answers an authenticated Open Finance call that lacks the required scope with 403 and an
 * {@code insufficient_scope} DPoP challenge (RFC 6750 section 3.1, RFC 9449 section 7.1).
 */
public final class OpenFinanceAccessDeniedHandler implements AccessDeniedHandler {

    static final String INSUFFICIENT_SCOPE_CHALLENGE = "DPoP error=\"insufficient_scope\", algs=\"PS256 ES256\"";

    private final ObjectMapper objectMapper;

    public OpenFinanceAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, INSUFFICIENT_SCOPE_CHALLENGE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorResponse error = ErrorResponse.of(
                "FORBIDDEN",
                "Forbidden",
                MDC.get(OpenFinanceAuthenticationEntryPoint.CORRELATION_ID_KEY)
        );
        response.getWriter().write(objectMapper.writeValueAsString(error));
    }
}
