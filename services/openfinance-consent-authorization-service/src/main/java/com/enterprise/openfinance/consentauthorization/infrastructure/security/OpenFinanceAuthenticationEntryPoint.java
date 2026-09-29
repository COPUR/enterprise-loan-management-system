package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Set;

/**
 * Answers unauthenticated calls to the Open Finance API with 401, a DPoP challenge (RFC 9449 section 7.1) and the
 * consent API's JSON error body.
 * <p>
 * The challenge advertises the configured proof algorithms ({@code algs}). A request without credentials gets no
 * {@code error} attribute (RFC 6750 section 3.1); a rejected token or proof gets the OAuth error code
 * ({@code invalid_request}, {@code invalid_token} or {@code invalid_dpop_proof}) and never an
 * {@code error_description}, so validation detail does not leak.
 * <p>
 * Not a Spring bean on purpose: {@code InternalBearerAuthenticationFilter} injects the single
 * {@link AuthenticationEntryPoint} bean by type.
 */
public final class OpenFinanceAuthenticationEntryPoint implements AuthenticationEntryPoint {

    static final String CORRELATION_ID_KEY = "correlationId";
    static final String INVALID_TOKEN = "invalid_token";
    private static final Set<String> CHALLENGE_ERRORS = Set.of("invalid_request", INVALID_TOKEN, "invalid_dpop_proof");

    private final ObjectMapper objectMapper;
    private final DpopProofAlgorithms proofAlgorithms;

    public OpenFinanceAuthenticationEntryPoint(ObjectMapper objectMapper, DpopProofAlgorithms proofAlgorithms) {
        this.objectMapper = objectMapper;
        this.proofAlgorithms = proofAlgorithms;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(authException));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorResponse error = ErrorResponse.of("UNAUTHORIZED", "Unauthorized", MDC.get(CORRELATION_ID_KEY));
        response.getWriter().write(objectMapper.writeValueAsString(error));
    }

    private String challenge(AuthenticationException authException) {
        String algs = "algs=\"" + proofAlgorithms.challengeValue() + "\"";
        if (!(authException instanceof OAuth2AuthenticationException rejected)) {
            return "DPoP " + algs;
        }
        String code = rejected.getError().getErrorCode();
        return "DPoP error=\"" + (CHALLENGE_ERRORS.contains(code) ? code : INVALID_TOKEN) + "\", " + algs;
    }
}
