package com.bank.payment.infrastructure.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Enforces mandatory FAPI 2.0 DPoP and interaction ID headers on /api/v1/payments/** endpoints.
 */
@Component
public class PaymentFapiSecurityFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;

    public PaymentFapiSecurityFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/api/v1/payments");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith("DPoP ") || authorization.substring(5).isBlank()) {
            PaymentApiExceptionHandler.writeError(
                    request,
                    response,
                    objectMapper,
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "Authorization header must use non-blank DPoP token"
            );
            return;
        }

        String dpopProof = request.getHeader("DPoP");
        if (dpopProof == null || dpopProof.isBlank()) {
            PaymentApiExceptionHandler.writeError(
                    request,
                    response,
                    objectMapper,
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "DPoP header is required"
            );
            return;
        }

        String interactionId = request.getHeader(PaymentApiExceptionHandler.INTERACTION_ID_HEADER);
        if (interactionId == null || interactionId.isBlank()) {
            PaymentApiExceptionHandler.writeError(
                    request,
                    response,
                    objectMapper,
                    HttpServletResponse.SC_BAD_REQUEST,
                    "INVALID_REQUEST",
                    "X-FAPI-Interaction-ID header is required"
            );
            return;
        }

        response.setHeader(PaymentApiExceptionHandler.INTERACTION_ID_HEADER, interactionId);
        filterChain.doFilter(request, response);
    }
}
